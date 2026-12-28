package com.limelight.backup;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Xml;

import com.limelight.R;
import com.limelight.utils.LocalizedException;
import com.limelight.utils.Secrets;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Stores backups on a WebDAV server like Nextcloud, ownCloud, Synology or Jianguoyun. They are in a folder of
 * their own inside the configured address, which is created when it is needed.
 */
final class WebDav {
    /** Like the names of the backups, from before the app was called Thumblight. Existing backups stay in use. */
    static final String FOLDER = "MoonlightMobile";
    static final String PREFS = "webdav";
    private static final String DAV = "DAV:";
    private static final String PROPERTIES = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>";
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(false) // uploads would become downloads
            .build();

    /** The address and the login. */
    static final class Server {
        final String url;
        final String user;
        final String password;

        Server(String url, String user, String password) {
            this.url = url.trim();
            this.user = user.trim();
            this.password = password;
        }

        boolean isSet() {
            return !url.isEmpty();
        }

        private String secretName() {
            return "webdav:" + Secrets.serverOf(url) + "/" + user;
        }

        static Server load(Context context) {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            Server server = new Server(prefs.getString("url", ""), prefs.getString("user", ""), "");
            return server.isSet() ? new Server(server.url, server.user, Secrets.get(context, server.secretName())) : server;
        }

        void save(Context context) {
            Secrets.put(context, load(context).secretName(), "");
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("url", url).putString("user", user).apply();
            if (isSet()) {
                Secrets.put(context, secretName(), password);
            }
        }
    }

    static final class RemoteFile {
        final String name;
        final long size;
        /** 0 if the server does not tell. */
        final long modified;

        RemoteFile(String name, long size, long modified) {
            this.name = name;
            this.size = size;
            this.modified = modified;
        }
    }

    private final HttpUrl root;
    private final HttpUrl folder;
    private final String authorization;

    WebDav(Server server) throws LocalizedException {
        String url = server.url.contains("://") ? server.url : "https://" + server.url;
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) {
            throw new LocalizedException(R.string.webdav_bad_address);
        }
        root = parsed.newBuilder().addPathSegment("").query(null).fragment(null).build(); // ends with a slash now
        boolean isFolder = root.pathSize() > 1 && root.pathSegments().get(root.pathSize() - 2).equalsIgnoreCase(FOLDER);
        folder = isFolder ? root : root.newBuilder().addPathSegment(FOLDER).addPathSegment("").build();
        authorization = server.user.isEmpty() && server.password.isEmpty() ? null
                : Credentials.basic(server.user, server.password, StandardCharsets.UTF_8);
    }

    private Request.Builder request(HttpUrl url) {
        Request.Builder request = new Request.Builder().url(url);
        return authorization == null ? request : request.header("Authorization", authorization);
    }

    private static Response send(Request request) throws IOException {
        Response response = HTTP.newCall(request).execute();
        int code = response.code();
        if (code == 401 || code == 403 || code >= 300 && code < 400) {
            String location = response.header("Location");
            response.close();
            throw code < 400 ? new LocalizedException(R.string.webdav_redirect, location == null ? "?" : location)
                    : new LocalizedException(R.string.webdav_login_failed, code);
        }
        return response;
    }

    private Response properties(HttpUrl url, int depth) throws IOException {
        return send(request(url).header("Depth", String.valueOf(depth))
                .method("PROPFIND", RequestBody.create(PROPERTIES, MediaType.get("application/xml; charset=utf-8"))).build());
    }

    private static void check(Response response) throws IOException {
        if (response.code() == 507) {
            throw new LocalizedException(R.string.webdav_full);
        } else if (!response.isSuccessful()) {
            throw new LocalizedException(R.string.webdav_error, response.code());
        }
    }

    /** Checks the login and creates the folder. */
    void prepare() throws IOException {
        try (Response response = properties(folder, 0)) {
            if (response.code() == 207) {
                return;
            } else if (response.isSuccessful() || response.code() == 405 || response.code() == 501) {
                throw new LocalizedException(R.string.webdav_not_supported);
            } else if (response.code() != 404 && response.code() != 409) {
                check(response);
            }
        }
        // Not every server can create several folders at once
        HttpUrl.Builder path = folder.newBuilder().encodedPath("/");
        List<String> segments = folder.encodedPathSegments();
        for (int i = 0; i < segments.size() - 1; i++) {
            HttpUrl url = path.setEncodedPathSegment(i, segments.get(i)).addPathSegment("").build();
            if (i < root.pathSize() - 2) {
                continue; // above the configured address
            }
            try (Response existing = properties(url, 0)) {
                if (existing.isSuccessful()) {
                    continue;
                }
            }
            try (Response response = send(request(url).method("MKCOL", null).build())) {
                if (!response.isSuccessful() && response.code() != 405) { // it exists already
                    throw new LocalizedException(R.string.webdav_no_folder, response.code());
                }
            }
        }
    }

    private HttpUrl file(String name) {
        HttpUrl.Builder builder = folder.newBuilder();
        return builder.setPathSegment(folder.pathSize() - 1, name).build();
    }

    void upload(File file, String name) throws IOException {
        try (Response response = send(request(file(name)).put(RequestBody.create(file, MediaType.get("application/octet-stream"))).build())) {
            check(response);
        }
    }

    void download(String name, File target) throws IOException {
        try (Response response = send(request(file(name)).build())) {
            check(response);
            ResponseBody body = response.body();
            try (InputStream in = body.byteStream(); FileOutputStream out = new FileOutputStream(target)) {
                Backup.copy(in, out);
            }
        }
    }

    void delete(String name) throws IOException {
        try (Response response = send(request(file(name)).delete().build())) {
            if (response.code() != 404) {
                check(response);
            }
        }
    }

    /** The files in the folder, the newest first. */
    List<RemoteFile> list() throws IOException {
        try (Response response = properties(folder, 1)) {
            if (response.code() == 404 || response.code() == 409) {
                return new ArrayList<>();
            }
            check(response);
            if (response.code() != 207) {
                throw new LocalizedException(R.string.webdav_not_supported); // a usual web page
            }
            List<RemoteFile> files = parse(response.body().string());
            Collections.sort(files, (a, b) -> a.modified != b.modified ? Long.compare(b.modified, a.modified) : b.name.compareTo(a.name));
            return files;
        }
    }

    static List<RemoteFile> parse(String xml) throws IOException {
        List<RemoteFile> files = new ArrayList<>();
        try {
            XmlPullParser parser = Xml.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            parser.setInput(new StringReader(xml));
            String href = null;
            long size = 0;
            long modified = 0;
            boolean isFolder = false;
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                if (!DAV.equals(parser.getNamespace())) {
                    continue;
                }
                String tag = parser.getName();
                if (event == XmlPullParser.START_TAG) {
                    switch (tag) {
                        case "response":
                            href = null;
                            size = modified = 0;
                            isFolder = false;
                            break;
                        case "collection":
                            isFolder = true;
                            break;
                        case "href":
                            href = href == null ? parser.nextText().trim() : href;
                            break;
                        case "getcontentlength":
                            size = number(parser.nextText());
                            break;
                        case "getlastmodified":
                            modified = date(parser.nextText());
                            break;
                        default:
                            break;
                    }
                } else if (event == XmlPullParser.END_TAG && tag.equals("response") && href != null && !isFolder) {
                    // Some servers return paths, others complete addresses
                    HttpUrl url = HttpUrl.get("http://localhost/").resolve(href);
                    String name = url == null ? "" : url.pathSegments().get(url.pathSize() - 1);
                    if (!name.isEmpty()) {
                        files.add(new RemoteFile(name, size, modified));
                    }
                }
            }
        } catch (XmlPullParserException e) {
            throw new LocalizedException(R.string.webdav_not_supported);
        }
        return files;
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long date(String text) {
        SimpleDateFormat format = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("GMT"));
        try {
            return format.parse(text.trim()).getTime();
        } catch (ParseException e) {
            return 0;
        }
    }
}
