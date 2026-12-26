package ua.borya.control;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/** TCP-зв'язок: один JSON-об'єкт на рядок. Колбеки викликаються з мережевих потоків. */
public final class Link implements AutoCloseable {
    private final Consumer<String> onMessage;
    private final Runnable onConnect;
    private final Runnable onDisconnect;
    private final List<Socket> peers = new CopyOnWriteArrayList<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> daemon(r, "borya-writer"));
    private volatile boolean running = true;
    private volatile ServerSocket server;
    private volatile Socket pending;
    private volatile String error = "";

    private Link(Consumer<String> onMessage, Runnable onConnect, Runnable onDisconnect) {
        this.onMessage = onMessage;
        this.onConnect = onConnect;
        this.onDisconnect = onDisconnect;
    }

    public static Link server(String host, int port, Consumer<String> onMessage,
                              Runnable onConnect, Runnable onDisconnect) {
        Link link = new Link(onMessage, onConnect, onDisconnect);
        try {
            ServerSocket socket = new ServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(InetAddress.getByName(host), port));
            link.server = socket;
            daemon(link::acceptLoop, "borya-accept").start();
        } catch (IOException e) {
            link.error = "порт зайнятий або хост невірний: " + e.getMessage();
        }
        return link;
    }

    public static Link client(String host, int port, Consumer<String> onMessage,
                              Runnable onConnect, Runnable onDisconnect) {
        Link link = new Link(onMessage, onConnect, onDisconnect);
        daemon(() -> link.connectLoop(host, port), "borya-connect").start();
        return link;
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = server.accept();
                daemon(() -> read(socket), "borya-read").start();
            } catch (IOException e) {
                if (running) error = e.getMessage();
                return;
            }
        }
    }

    private void connectLoop(String host, int port) {
        while (running) {
            try (Socket socket = new Socket()) {
                pending = socket;
                socket.connect(new InetSocketAddress(host, port), 2000);
                error = "";
                read(socket);
            } catch (IOException e) {
                error = e.getMessage();
            }
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void read(Socket socket) {
        peers.add(socket);
        try (socket) {
            if (!running) return;
            socket.setTcpNoDelay(true);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            onConnect.run();
            String line;
            while (running && (line = in.readLine()) != null) {
                onMessage.accept(line);
            }
        } catch (IOException ignored) {
            // з'єднання закрите
        } finally {
            peers.remove(socket);
            if (running) onDisconnect.run();
        }
    }

    public void send(String line) {
        byte[] data = (line + "\n").getBytes(StandardCharsets.UTF_8);
        try {
            writer.execute(() -> {
                for (Socket socket : peers) {
                    try {
                        OutputStream out = socket.getOutputStream();
                        out.write(data);
                        out.flush();
                    } catch (IOException e) {
                        closeQuietly(socket);
                    }
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Link уже закрито
        }
    }

    public int peerCount() {
        return peers.size();
    }

    public String error() {
        return error;
    }

    @Override
    public void close() {
        running = false;
        writer.shutdownNow();
        closeQuietly(server);
        closeQuietly(pending);
        peers.forEach(Link::closeQuietly);
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Exception ignored) {
            // нічого робити
        }
    }
}
