package com.anjunar.scalaee.rs.rs0.exp6.resteasy;

import java.io.IOException;
import java.net.InetSocketAddress;

import io.undertow.Undertow;
import io.undertow.servlet.Servlets;
import io.undertow.servlet.api.DeploymentInfo;
import io.undertow.servlet.api.DeploymentManager;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jboss.resteasy.plugins.server.servlet.HttpServlet30Dispatcher;

/**
 * Experiment 6's comparison: RESTEasy 7.0.5 as a servlet (HttpServlet30Dispatcher, as resteasy-undertow deploys it) on
 * Undertow's servlet module, and a bare servlet on the same container that writes the bytes of 15.2's request.
 * `serve rest|bare|all` as exp6's own server: binds a free port, prints `READY <port>`, serves until `GET /shutdown` or
 * the end of standard input.
 */
public final class Serve {
    private Serve() {}

    /** What every request gets from it: 15.2's response, as RESTEasy writes it. */
    public static final class Bare extends HttpServlet {
        @Override
        protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
            response.setStatus(200);
            response.setContentType("application/json");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentLength(Document.BYTES.length);
            response.getOutputStream().write(Document.BYTES);
        }
    }

    private static volatile Undertow server;

    public static final class Shutdown extends HttpServlet {
        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
            response.setContentType("text/plain");
            response.getOutputStream().write("bye".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            response.flushBuffer();
            stopLater();
        }
    }

    private static void stopLater() {
        Thread t = new Thread(() -> {
            try { Thread.sleep(100); } catch (InterruptedException ignored) {}
            Undertow s = server;
            if (s != null) s.stop();
            System.exit(0);
        }, "exp6-stop");
        t.setDaemon(true);
        t.start();
    }

    public static void main(String[] args) throws Exception {
        String kind = args.length == 2 && args[0].equals("serve") ? args[1] : "";
        if (!kind.equals("rest") && !kind.equals("bare") && !kind.equals("all")) {
            System.err.println("usage: serve rest|bare|all");
            System.exit(2);
        }
        String ignored = Document.TEXT;
        DeploymentInfo info = Servlets.deployment()
            .setClassLoader(Serve.class.getClassLoader())
            .setContextPath("/")
            .setDeploymentName("exp6.war")
            .addServlet(Servlets.servlet("shutdown", Shutdown.class).addMapping("/shutdown"));
        if (!kind.equals("bare")) {
            info.addServlet(Servlets.servlet("resteasy", HttpServlet30Dispatcher.class)
                .addInitParam("jakarta.ws.rs.Application", Resources.App.class.getName())
                .addInitParam("resteasy.servlet.mapping.prefix", "/api")
                .addMapping("/api/*")
                .setAsyncSupported(true));
        }
        if (kind.equals("bare")) info.addServlet(Servlets.servlet("bare", Bare.class).addMapping("/api/*"));
        if (kind.equals("all")) info.addServlet(Servlets.servlet("bare", Bare.class).addMapping("/bare/*"));
        DeploymentManager manager = Servlets.defaultContainer().addDeployment(info);
        manager.deploy();
        Undertow u = Undertow.builder().addHttpListener(0, "127.0.0.1").setHandler(manager.start()).build();
        u.start();
        server = u;
        System.out.println("READY " + ((InetSocketAddress) u.getListenerInfo().get(0).getAddress()).getPort());
        System.out.flush();
        while (System.in.read() >= 0) {}
        u.stop();
        System.exit(0);
    }
}
