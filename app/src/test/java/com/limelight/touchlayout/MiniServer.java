package com.limelight.touchlayout;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Serves a few files over HTTP. */
final class MiniServer implements Closeable {
    final Map<String, byte[]> files = new ConcurrentHashMap<>();
    /** Paths of all requests. */
    final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    volatile int errorStatus;
    private final ServerSocket socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));

    MiniServer() throws IOException {
        Thread thread = new Thread(() -> {
            while (!socket.isClosed()) {
                try (Socket client = socket.accept()) {
                    answer(client);
                } catch (IOException e) {
                    // The client went away or the server was closed
                }
            }
        }, "Test server");
        thread.setDaemon(true);
        thread.start();
    }

    String url() {
        return "http://127.0.0.1:" + socket.getLocalPort() + "/data/";
    }

    private void answer(Socket client) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        InputStream in = client.getInputStream();
        while (!head.toString("UTF-8").endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) {
                return;
            }
            head.write(next);
        }
        String path = URLDecoder.decode(head.toString("UTF-8").split(" ")[1], "UTF-8").replaceFirst("^/data/", "");
        requests.add(path);
        byte[] body = files.get(path);
        int status = errorStatus != 0 ? errorStatus : body == null ? 404 : 200;
        if (status != 200) {
            body = "Nothing here".getBytes(StandardCharsets.UTF_8);
        }
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 " + status + " Status\r\nConnection: close\r\nContent-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
