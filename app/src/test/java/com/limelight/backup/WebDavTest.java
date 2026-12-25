package com.limelight.backup;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.utils.LocalizedException;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class WebDavTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final WebDavServer remote = new WebDavServer();

    @Before
    public void setUp() throws IOException {
        remote.server.start();
    }

    @After
    public void tearDown() throws IOException {
        remote.server.shutdown();
    }

    private interface Action {
        void run() throws IOException;
    }

    private static void assertFails(int text, Action action) throws IOException {
        try {
            action.run();
        } catch (LocalizedException e) {
            assertTrue(e.getText(ApplicationProvider.getApplicationContext()), e.is(text));
            return;
        }
        fail("No failure");
    }

    @Test
    public void filesGoIntoAFolderOfTheirOwn() throws IOException {
        WebDav dav = new WebDav(remote.login());
        assertTrue("nothing there yet", dav.list().isEmpty());
        dav.prepare();
        dav.prepare();
        assertTrue(remote.files.containsKey("/dav/MoonlightMobile/"));
        File file = folder.newFile();
        Files.write(file.toPath(), new byte[]{1, 2, 3});
        dav.upload(file, "MoonlightMobile-20261225-102030.zip");
        dav.upload(file, "with space.txt");
        List<WebDav.RemoteFile> files = dav.list();
        assertEquals(2, files.size());
        assertEquals("with space.txt", files.get(0).name);
        assertEquals("MoonlightMobile-20261225-102030.zip", files.get(1).name);
        assertEquals(3, files.get(1).size);
        assertEquals(1798194030000L, files.get(1).modified);

        File copy = folder.newFile();
        dav.download("MoonlightMobile-20261225-102030.zip", copy);
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(copy.toPath()));
        dav.delete("MoonlightMobile-20261225-102030.zip");
        dav.delete("MoonlightMobile-20261225-102030.zip");
        assertEquals(1, dav.list().size());
    }

    @Test
    public void addressesCanBeWrittenDifferently() throws IOException {
        String withoutSlash = remote.url().replaceAll("/$", "");
        for (String url : new String[]{withoutSlash, " " + remote.url() + " ", remote.url() + "MoonlightMobile",
                remote.url() + "moonlightmobile/", withoutSlash + "/a/b"}) {
            new WebDav(new WebDav.Server(url, WebDavServer.USER, WebDavServer.PASSWORD)).list();
        }
        // Missing folders of the address itself are created too, but only the last one
        remote.files.put("/dav/a/", new byte[0]);
        new WebDav(new WebDav.Server(withoutSlash + "/a/b", WebDavServer.USER, WebDavServer.PASSWORD)).prepare();
        assertTrue(remote.files.containsKey("/dav/a/b/MoonlightMobile/"));
        assertFails(R.string.webdav_bad_address, () -> new WebDav(new WebDav.Server("ftp://x", "", "")));
        assertFails(R.string.webdav_bad_address, () -> new WebDav(new WebDav.Server("not a server", "", "")));
    }

    @Test
    public void failuresAreExplained() throws IOException {
        assertFails(R.string.webdav_login_failed, () -> new WebDav(new WebDav.Server(remote.url(), "x", "y")).prepare());
        assertFails(R.string.webdav_error, () -> new WebDav(remote.login()).download("missing", folder.newFile()));
        int[] code = {0};
        remote.server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return new MockResponse().setResponseCode(code[0]).setHeader("Location", "https://other/dav/").setBody("<html>");
            }
        });
        WebDav dav = new WebDav(remote.login());
        code[0] = 405;
        assertFails(R.string.webdav_not_supported, dav::prepare);
        code[0] = 301;
        assertFails(R.string.webdav_redirect, dav::prepare);
        assertFails(R.string.webdav_redirect, () -> dav.upload(folder.newFile(), "a"));
        code[0] = 507;
        assertFails(R.string.webdav_full, () -> dav.upload(folder.newFile(), "a"));
        code[0] = 200;
        assertFails(R.string.webdav_not_supported, dav::list);
        assertFails(R.string.webdav_not_supported, dav::prepare);
        remote.server.shutdown();
        try {
            dav.prepare();
            fail();
        } catch (IOException e) {
            assertFalse(e instanceof LocalizedException);
        }
    }

    @Test
    public void answersOfDifferentServersAreUnderstood() throws IOException {
        List<WebDav.RemoteFile> nextcloud = WebDav.parse("<?xml version=\"1.0\"?>\n<d:multistatus xmlns:d=\"DAV:\" xmlns:oc=\"http://owncloud.org/ns\">"
                + "<d:response><d:href>/remote.php/dav/files/me/MoonlightMobile/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>"
                + "<d:response><d:href>/remote.php/dav/files/me/MoonlightMobile/a%20%E4%B8%AD.zip</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>12</d:getcontentlength>"
                + "<d:getlastmodified>Fri, 25 Dec 2026 10:20:30 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>");
        assertEquals(1, nextcloud.size());
        assertEquals("a 中.zip", nextcloud.get(0).name);
        // The default namespace, complete addresses and no size
        List<WebDav.RemoteFile> other = WebDav.parse("<multistatus xmlns=\"DAV:\"><response><href>http://nas:5005/x/b.zip</href><propstat><prop>"
                + "<getlastmodified>nonsense</getlastmodified></prop></propstat></response></multistatus>");
        assertEquals("b.zip", other.get(0).name);
        assertEquals(0, other.get(0).size);
        assertEquals(0, other.get(0).modified);
    }
}
