package rc;

import jakarta.ws.rs.core.MultivaluedMap;
import org.jboss.resteasy.mock.MockDispatcherFactory;
import org.jboss.resteasy.mock.MockHttpRequest;
import org.jboss.resteasy.mock.MockHttpResponse;
import org.jboss.resteasy.spi.Dispatcher;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Experiment 5's requests against RESTEasy's mock dispatcher, a dispatcher per scenario. Writes a log in the form of
 * rs0's exp5: {@code === exp5-<scenario>}, {@code deployment: <warning>}, and per request
 * {@code <label> -> <status> [method] [{name=value,...}] [media type] [allow=...] | <warnings>}.
 *
 * <p>Arguments: the requests (src/generated/requests.tsv) and the log to write.
 */
public final class Compare {
    private Compare() {}

    private static final List<String> warnings = new ArrayList<>();
    private static int warned;

    public static void main(String[] args) throws Exception {
        System.setProperty("org.jboss.logging.provider", "jdk");
        Path tsv = Paths.get(args[0]);
        Path out = Paths.get(args[1]);

        // RESTEasy's warnings (JBoss Logging on java.util.logging) are kept with the request that caused them.
        Logger root = Logger.getLogger("");
        for (Handler h : root.getHandlers()) root.removeHandler(h);
        Formatter formatter = new SimpleFormatter();
        root.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                if (r.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(formatter.formatMessage(r).replaceAll("\\s+", " ").trim());
                    warned++;
                }
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });

        Map<String, List<String[]>> requests = new LinkedHashMap<>();
        for (String line : Files.readAllLines(tsv, StandardCharsets.UTF_8)) {
            if (line.isEmpty()) continue;
            String[] c = line.split("\t", -1);
            requests.computeIfAbsent(c[0], k -> new ArrayList<>()).add(c);
        }

        int count = 0;
        Files.createDirectories(out.toAbsolutePath().getParent());
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
            for (Map.Entry<String, Class<?>[]> s : Scenarios.all().entrySet()) {
                warnings.clear();
                Dispatcher d = MockDispatcherFactory.createDispatcher();
                for (Class<?> c : s.getValue()) d.getRegistry().addPerRequestResource(c);
                w.print("=== exp5-" + s.getKey() + "\n");
                for (String x : warnings) w.print("deployment: " + x + "\n");
                for (String[] r : requests.getOrDefault(s.getKey(), List.of())) {
                    w.print(r[1] + " -> " + answer(d, r[2], r[3], r[4], r[5]) + "\n");
                    count++;
                }
            }
        }
        System.out.println("resteasy-compare: " + Scenarios.all().size() + " scenarios, " + count + " requests, " + warned
                + " warnings; written to " + out.toAbsolutePath());
    }

    private static String answer(Dispatcher d, String method, String target, String accept, String contentType) throws Exception {
        warnings.clear();
        Stub.last = null;
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        String query = q < 0 ? null : target.substring(q + 1);
        // As a servlet container passes it: the request URL with the raw path as sent, no context path.
        MockHttpRequest req = MockHttpRequest.create(method, "http://localhost" + path, query, "");
        if (!accept.isEmpty()) req.header("Accept", accept);
        if (!contentType.isEmpty()) req.header("Content-Type", contentType);
        MockHttpResponse resp = new MockHttpResponse();
        d.invoke(req, resp);

        StringBuilder sb = new StringBuilder().append(resp.getStatus());
        MultivaluedMap<String, Object> headers = resp.getOutputHeaders();
        if (Stub.last != null) {
            sb.append(' ').append(Stub.last);
            List<Object> type = header(headers, "Content-Type");
            if (!type.isEmpty()) sb.append(' ').append(type.get(0).toString().split(";")[0].trim().toLowerCase(Locale.ROOT));
        } else {
            if (resp.getStatus() == 200 && method.equals("OPTIONS")) sb.append(" automatic-options");
            TreeSet<String> verbs = new TreeSet<>();
            for (Object a : header(headers, "Allow"))
                for (String v : a.toString().split(","))
                    if (!v.isBlank()) verbs.add(v.trim().toUpperCase(Locale.ROOT));
            if (!verbs.isEmpty()) sb.append(" allow=").append(String.join(",", verbs));
        }
        if (!warnings.isEmpty()) sb.append(" | ").append(String.join("; ", warnings));
        return sb.toString();
    }

    private static List<Object> header(MultivaluedMap<String, Object> headers, String name) {
        for (Map.Entry<String, List<Object>> e : headers.entrySet())
            if (e.getKey().equalsIgnoreCase(name) && e.getValue() != null) return e.getValue();
        return List.of();
    }
}
