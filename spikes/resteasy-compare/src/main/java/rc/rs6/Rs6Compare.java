package rc.rs6;

import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.container.AsyncResponse;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.mock.MockDispatcherFactory;
import org.jboss.resteasy.mock.MockHttpRequest;
import org.jboss.resteasy.mock.MockHttpResponse;
import org.jboss.resteasy.core.SynchronousDispatcher;
import org.jboss.resteasy.core.SynchronousExecutionContext;
import org.jboss.resteasy.spi.Dispatcher;

import java.io.PrintWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Logger;

/**
 * RS6's corpus (docs/rs6/report.md) against RESTEasy 7.0.5's mock dispatcher: the requests of server-tests' scenarios
 * resources, negotiation, shadowing, parameters-converted, parameters-bean, constructor, results, exceptions, body,
 * async-response, streams and rs6-readers, printed in the conformance program's form
 * ({@code METHOD target [Name: value]... <n bytes> -> status name=value ... | body}), a body with a control character as
 * its bytes in hex and characters beyond ASCII as {@code \}u escapes, as server-tests prints them.
 *
 * <p>The mock answers {@code AsyncResponse} in the thread of the request, which waits until the response is resumed or
 * its timeout passes; each such request runs in a thread of its own, and the answer is printed as the request's line.
 *
 * <p>Argument: the log to write.
 */
public final class Rs6Compare {
    private Rs6Compare() {}

    private static PrintWriter out;

    public static void main(String[] args) throws Exception {
        System.setProperty("org.jboss.logging.provider", "jdk");
        Logger root = Logger.getLogger("");
        for (Handler h : root.getHandlers()) root.removeHandler(h);
        Path file = Paths.get(args[0]);
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8))) {
            out = w;
            resources();
            negotiation();
            shadowing();
            converted();
            bean();
            constructor();
            results();
            exceptions();
            body();
            asyncResponse();
            streams();
            readers();
        }
        System.out.println("rs6-compare: written to " + file.toAbsolutePath());
        System.exit(0);
    }

    private static Dispatcher dispatcher(Class<?>[] resources, Class<?>... providers) {
        Dispatcher d = MockDispatcherFactory.createDispatcher();
        for (Class<?> p : providers) d.getProviderFactory().registerProvider(p);
        for (Class<?> r : resources) d.getRegistry().addPerRequestResource(r);
        return d;
    }

    private static Class<?>[] classes(Class<?>... cs) { return cs; }

    private record Req(String method, String target, byte[] body, String[] headers) {}

    private static Req req(String method, String target, String body, String... headers) {
        return new Req(method, target, body == null ? null : body.getBytes(StandardCharsets.UTF_8), headers);
    }

    private static Req get(String target, String... headers) { return new Req("GET", target, null, headers); }

    private static String describe(Req r) {
        StringBuilder line = new StringBuilder(r.method()).append(' ').append(r.target());
        for (int i = 0; i < r.headers().length; i += 2) line.append(" [").append(r.headers()[i]).append(": ").append(r.headers()[i + 1]).append(']');
        if (r.body() != null) line.append(" <").append(r.body().length).append(" bytes>");
        return line.toString();
    }

    /**
     * The mock's request with the context a container gives: an asynchronous context, which {@code AsyncResponse} and a
     * {@code CompletionStage} result need, and an empty entity stream where the request has no body.
     */
    private static MockHttpRequest mock(Dispatcher d, Req r, MockHttpResponse resp) throws Exception {
        MockHttpRequest m = MockHttpRequest.create(r.method(), URI.create("http://localhost" + r.target()), URI.create("http://localhost/"));
        for (int i = 0; i < r.headers().length; i += 2) m.header(r.headers()[i], r.headers()[i + 1]);
        m.content(r.body() == null ? new byte[0] : r.body());
        m.setAsynchronousContext(new SynchronousExecutionContext((SynchronousDispatcher) d, m, resp));
        return m;
    }

    /** The answer in server-tests' form; for {@code HEAD} without the body, which a container does not send. */
    private static String show(Req r, MockHttpResponse resp) {
        String shown = show(resp);
        if (!r.method().equals("HEAD")) return shown;
        int bar = shown.indexOf(" | ");
        return bar < 0 ? shown : shown.substring(0, bar);
    }

    private static String show(MockHttpResponse resp) {
        StringBuilder line = new StringBuilder().append(resp.getStatus());
        MultivaluedMap<String, Object> h = resp.getOutputHeaders();
        for (Map.Entry<String, List<Object>> e : h.entrySet())
            for (Object v : e.getValue()) line.append(' ').append(e.getKey().toLowerCase()).append('=').append(v);
        byte[] bytes = resp.getOutput();
        if (bytes != null && bytes.length > 0) {
            boolean control = false;
            for (byte b : bytes) if (b >= 0 && b < 32 && b != '\n') control = true;
            if (control) {
                line.append(" | bytes ");
                for (byte b : bytes) line.append(String.format("%02x", b & 0xff));
            } else {
                StringBuilder text = new StringBuilder();
                for (char c : new String(bytes, StandardCharsets.UTF_8).toCharArray()) {
                    if (c < 128) text.append(c);
                    else text.append(String.format("\\u%04x", (int) c));
                }
                line.append(" | ").append(text);
            }
        }
        return line.toString();
    }

    private static String thrown(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getCause() != c) c = c.getCause();
        return "thrown " + t.getClass().getSimpleName() + ": " + c.getClass().getSimpleName() + ": " + c.getMessage();
    }

    private static void print(String line) { out.print(line.replace("\n", "\\n") + "\n"); }

    private static void send(Dispatcher d, Req r) {
        String answer;
        try {
            MockHttpResponse resp = new MockHttpResponse();
            d.invoke(mock(d, r, resp), resp);
            answer = show(r, resp);
        } catch (Throwable t) {
            answer = thrown(t);
        }
        print(describe(r) + " -> " + answer);
    }

    /** A request whose answer may come later: its thread, its response and what it threw. */
    private static final class Started {
        final Req req;
        final MockHttpResponse resp = new MockHttpResponse();
        final Thread thread;
        volatile Throwable failure;

        Started(Dispatcher d, Req req) throws Exception {
            this.req = req;
            MockHttpRequest m = mock(d, req, resp);
            this.thread = new Thread(() -> {
                try {
                    d.invoke(m, resp);
                } catch (Throwable t) {
                    failure = t;
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        void finish(long millis) throws InterruptedException {
            thread.join(millis);
            String answer = thread.isAlive() ? "waiting" : failure != null ? thrown(failure) : show(req, resp);
            print(describe(req) + " -> " + answer);
        }
    }

    private static AsyncResponse pending(String name) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            AsyncResponse r = Rs6.AsyncResource.pending.get(name);
            if (r != null) return r;
            Thread.sleep(10);
        }
        throw new IllegalStateException("no AsyncResponse for " + name);
    }

    // --- the scenarios, as server-tests' Main sends them

    private static void resources() {
        out.print("=== resources\n");
        Dispatcher d = dispatcher(classes(Rs6.Widgets.class));
        send(d, get("/widgets"));
        send(d, get("/widgets?page=2&tag=a&tag=b&limit=5"));
        send(d, get("/widgets/7"));
        send(d, get("/widgets/abc"));
        send(d, get("/widgets/1/name"));
        send(d, get("/widgets/2/name"));
        send(d, req("POST", "/widgets", "hello", "Content-Type", "text/plain"));
        send(d, req("PUT", "/widgets/3", "three", "Content-Type", "text/plain"));
        send(d, req("DELETE", "/widgets/1", null));
        send(d, req("DELETE", "/widgets/2", null));
        send(d, get("/widgets/count"));
        send(d, get("/widgets/ratio"));
        send(d, get("/widgets/flag"));
        send(d, get("/widgets/bytes"));
        send(d, get("/widgets/any?kind=int"));
        send(d, get("/widgets/any?kind=text"));
        send(d, req("HEAD", "/widgets/7", null));
        send(d, req("OPTIONS", "/widgets/7", null));
        send(d, req("PATCH", "/widgets/7", null));
        send(d, get("/gadgets"));
        send(d, get("/widgets/7", "Accept", "image/png"));
        send(d, req("POST", "/widgets", "{}", "Content-Type", "application/json"));
        send(d, get("/widgets/7", "Accept", "text"));
        send(d, req("POST", "/widgets", "x", "Content-Type", "text"));
    }

    private static void negotiation() {
        out.print("=== negotiation\n");
        Dispatcher d = dispatcher(classes(Rs6.Widgets.class));
        send(d, get("/widgets/plain"));
        send(d, get("/widgets/plain", "Accept", "text/html"));
        send(d, get("/widgets/plain", "Accept", "text/*"));
        send(d, get("/widgets/plain", "Accept", "application/*"));
        send(d, get("/widgets/json", "Accept", "text/plain;q=0.5, application/json"));
        send(d, get("/widgets/json", "Accept", "text/plain"));
        send(d, get("/widgets/json", "Accept", "text/plain, application/json"));
        send(d, get("/widgets/count", "Accept", "application/json"));
        send(d, get("/widgets/count", "Accept", "text/*"));
    }

    private static void shadowing() {
        out.print("=== shadowing\n");
        Dispatcher d = dispatcher(classes(Rs6.UserResource.class, Rs6.UsersResource.class));
        send(d, get("/users"));
        send(d, get("/users/5"));
        send(d, get("/users/5/settings"));
        send(d, get("/users/5/profile"));
    }

    private static void converted() {
        out.print("=== parameters-converted\n");
        Dispatcher d = dispatcher(classes(Rs6.Params.class), Rs6.MoneyConverters.class, Rs6.OtherMoneyConverters.class);
        String uuid = "123e4567-e89b-12d3-a456-426614174000";
        send(d, get("/params/path/1/2/" + uuid + "/a%20b+c"));
        send(d, get("/params/path/1/x/" + uuid + "/s"));
        send(d, get("/params/path/1/2/not-a-uuid/s"));
        send(d, get("/params/encoded/a%20b?q=c%20d+e"));
        send(d, get("/params/query?n=4&t=b&t=a&t=b&b=TRUE&c=z&big=1.50&d=given"));
        send(d, get("/params/query"));
        send(d, get("/params/query?n=x"));
        send(d, get("/params/query?b=yes"));
        send(d, get("/params/query?c=zz"));
        send(d, get("/params/required"));
        send(d, get("/params/required?n=5"));
        send(d, get("/params/header", "X-Count", "3", "X-Tag", "a", "X-Tag", "b"));
        send(d, get("/params/header", "X-Count", "three"));
        send(d, get("/params/header"));
        send(d, get("/params/cookie", "Cookie", "session=s1; theme=\"dark\"; $Path=/x; n=2"));
        send(d, get("/params/cookie", "Cookie", "theme=light"));
        send(d, get("/params/cookie", "Cookie", "session=s1; theme=light; n=two"));
        send(d, get("/params/matrix/car;color=red;n=1;n=2"));
        send(d, get("/params/matrix/car;n=one"));
        send(d, req("POST", "/params/form", "name=Ada+L%2E&n=3&t=x&t=y", "Content-Type", "application/x-www-form-urlencoded"));
        send(d, req("POST", "/params/form", "n=3", "Content-Type", "application/x-www-form-urlencoded"));
        send(d, req("POST", "/params/form", "name=x&n=three", "Content-Type", "application/x-www-form-urlencoded"));
        List<Req> described = List.of(get("/params/described?slug=s1&code=ab&span=1-3&color=Green&size=s"), get("/params/described?color=Blue"),
                get("/params/described?span=13"));
        try {
            Dispatcher dd = dispatcher(classes(Rs6.Described.class));
            for (Req r : described) send(dd, r);
        } catch (RuntimeException e) {
            // RESTEasy refuses the class when it is registered: no request reaches it.
            for (Req r : described) print(describe(r) + " -> refused at deployment: " + e.getMessage().replace("rc.rs6.Rs6$", ""));
        }
        send(d, get("/params/money?price=12.5EUR"));
        send(d, get("/params/money?price=12"));
        send(d, get("/params/money?price=free"));
    }

    private static void bean() {
        out.print("=== parameters-bean\n");
        Dispatcher d = dispatcher(classes(Rs6.Beans.class));
        send(d, get("/beans?q=x&sort=a&sort=b", "X-Trace", "t1"));
        send(d, get("/beans"));
        send(d, get("/beans?page=zz"));
    }

    private static void constructor() {
        out.print("=== constructor\n");
        Rs6.Made.count = 0;
        Dispatcher d = dispatcher(classes(Rs6.Made.class));
        send(d, get("/made/5?v=true"));
        send(d, get("/made/6"));
        send(d, get("/made/x"));
    }

    private static void results() {
        out.print("=== results\n");
        Dispatcher d = dispatcher(classes(Rs6.ResultsResource.class));
        for (String p : List.of("unit", "none", "some", "response", "typed", "now", "later-none", "null")) send(d, get("/results/" + p));
        send(d, req("HEAD", "/results/some", null));
        send(d, get("/results/response", "Accept", "text/html"));
        send(d, get("/results/response", "Accept", "text/*"));
    }

    private static void exceptions() {
        out.print("=== exceptions\n");
        Dispatcher d = dispatcher(classes(Rs6.ResultsResource.class, Rs6.Widgets.class));
        for (String p : List.of("failed", "broken", "not-found", "with-entity", "crash")) send(d, get("/results/" + p));
        send(d, get("/widgets/any?kind=other"));
    }

    private static void body() {
        out.print("=== body\n");
        Dispatcher d = dispatcher(classes(Rs6.BodyResource.class));
        send(d, req("POST", "/body/text", "héllo", "Content-Type", "text/plain;charset=UTF-8"));
        send(d, new Req("POST", "/body/text", "héllo".getBytes(StandardCharsets.ISO_8859_1), new String[] { "Content-Type", "text/plain;charset=ISO-8859-1" }));
        send(d, req("POST", "/body/bytes", "abc", "Content-Type", "application/octet-stream"));
        send(d, req("POST", "/body/text", null));
    }

    private static void asyncResponse() throws Exception {
        out.print("=== async-response\n");
        Rs6.AsyncResource.pending.clear();
        Rs6.AsyncResource.extended = false;
        Dispatcher d = dispatcher(classes(Rs6.AsyncResource.class));
        new Started(d, get("/rs3/async/now")).finish(5000);
        Started value = new Started(d, get("/rs3/async/value"));
        Started response = new Started(d, get("/rs3/async/response"));
        Started nul = new Started(d, get("/rs3/async/null"));
        Started mapped = new Started(d, get("/rs3/async/mapped"));
        Started unmapped = new Started(d, get("/rs3/async/unmapped"));
        Started cancelled = new Started(d, get("/rs3/async/cancelled"));
        boolean first = pending("value").resume("a value");
        boolean second = pending("value").resume("another value");
        if (!first || second) print("# value: resume " + first + ", again " + second);
        pending("response").resume(Response.status(201).entity("made").build());
        pending("null").resume((Object) null);
        pending("mapped").resume(new NotFoundException("gone"));
        pending("unmapped").resume(new IllegalStateException("it broke"));
        pending("cancelled").cancel(5);
        for (Started s : List.of(value, response, nul, mapped, unmapped, cancelled)) s.finish(5000);
        Started timeout = new Started(d, get("/rs3/async/timeout"));
        Started handled = new Started(d, get("/rs3/async/handled"));
        Started extended = new Started(d, get("/rs3/async/extended"));
        Thread.sleep(400);
        for (Started s : List.of(timeout, handled, extended)) s.finish(2000);
        new Started(d, get("/rs3/async/throws")).finish(5000);
    }

    private static void streams() {
        out.print("=== streams\n");
        Dispatcher d = dispatcher(classes(Rs6.StreamResource.class));
        for (String p : List.of("small", "large", "fails-early", "fails-late", "text")) send(d, get("/rs3/streams/" + p));
        send(d, req("HEAD", "/rs3/streams/large", null));
    }

    private static void readers() {
        out.print("=== rs6-readers\n");
        Dispatcher d = dispatcher(classes(Rs6.NoteResource.class), Rs6.NoteReader.class, Rs6.RefusedMapper.class);
        for (String text : List.of("hello", "refused", "unprocessable", "broken", "io")) send(d, req("POST", "/rs6/notes", text, "Content-Type", "text/x-note"));
    }
}
