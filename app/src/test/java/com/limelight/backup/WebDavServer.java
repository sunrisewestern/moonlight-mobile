package com.limelight.backup;

import androidx.annotation.NonNull;

import java.net.URLDecoder;
import java.util.Map;
import java.util.TreeMap;

import okhttp3.Credentials;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;

/** A WebDAV server that keeps its files in memory. Like most servers, it only creates one folder at a time. */
final class WebDavServer extends Dispatcher {
    static final String USER = "用户";
    static final String PASSWORD = "app password";

    final MockWebServer server = new MockWebServer();
    /** Paths to contents. Folders end with a slash. */
    final Map<String, byte[]> files = new TreeMap<>();
    int uploads;

    WebDavServer() {
        files.put("/dav/", new byte[0]);
        server.setDispatcher(this);
    }

    String url() {
        return server.url("/dav/").toString();
    }

    WebDav.Server login() {
        return new WebDav.Server(url(), USER, PASSWORD);
    }

    private static MockResponse status(int code) {
        return new MockResponse().setResponseCode(code);
    }

    @NonNull
    @Override
    public synchronized MockResponse dispatch(@NonNull RecordedRequest request) throws InterruptedException {
        try {
            if (!Credentials.basic(USER, PASSWORD, java.nio.charset.StandardCharsets.UTF_8).equals(request.getHeader("Authorization"))) {
                return status(401);
            }
            String path = URLDecoder.decode(request.getPath(), "UTF-8");
            switch (request.getMethod()) {
                case "PROPFIND":
                    return files.containsKey(path) ? properties(path, "1".equals(request.getHeader("Depth"))) : status(404);
                case "MKCOL":
                    String parent = path.substring(0, path.lastIndexOf('/', path.length() - 2) + 1);
                    if (files.containsKey(path) || !files.containsKey(parent)) {
                        return status(files.containsKey(path) ? 405 : 409);
                    }
                    files.put(path, new byte[0]);
                    return status(201);
                case "PUT":
                    if (!files.containsKey(path.substring(0, path.lastIndexOf('/') + 1))) {
                        return status(409);
                    }
                    files.put(path, request.getBody().readByteArray());
                    uploads++;
                    return status(201);
                case "GET":
                    return files.containsKey(path) ? status(200).setBody(new Buffer().write(files.get(path))) : status(404);
                case "DELETE":
                    return status(files.remove(path) == null ? 404 : 204);
                default:
                    return status(501);
            }
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    private MockResponse properties(String folder, boolean children) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?><D:multistatus xmlns:D=\"DAV:\" xmlns:x=\"other\">");
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            String path = file.getKey();
            boolean isFolder = path.endsWith("/");
            String below = path.startsWith(folder) ? path.substring(folder.length()) : null;
            if (path.equals(folder) || children && below != null && below.indexOf('/') < 0) {
                xml.append("<D:response><D:href>").append(path.replace(" ", "%20")).append("</D:href><D:propstat><D:prop><D:resourcetype>")
                        .append(isFolder ? "<D:collection/>" : "").append("</D:resourcetype><D:getcontentlength>")
                        .append(file.getValue().length).append("</D:getcontentlength><x:size>1</x:size>")
                        .append("<D:getlastmodified>Fri, 25 Dec 2026 10:20:30 GMT</D:getlastmodified></D:prop>")
                        .append("<D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>");
            }
        }
        return status(207).setHeader("Content-Type", "application/xml; charset=utf-8").setBody(xml.append("</D:multistatus>").toString());
    }
}
