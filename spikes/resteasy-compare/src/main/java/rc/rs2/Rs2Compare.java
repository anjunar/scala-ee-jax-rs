package rc.rs2;

import jakarta.ws.rs.core.MultivaluedMap;
import org.jboss.resteasy.mock.MockDispatcherFactory;
import org.jboss.resteasy.mock.MockHttpRequest;
import org.jboss.resteasy.mock.MockHttpResponse;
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
 * RS2's scenarios (server-tests Main: providers-entities, providers-filters, providers-mappers, variants,
 * preconditions, response-builder) against RESTEasy 7.0.5's mock dispatcher, printed in the conformance program's form:
 * {@code METHOD target [Name: value]... <n bytes> -> status name=value ... | body}. Header names in lower case, in the
 * order RESTEasy gives them; compare.mjs compares them as sets.
 *
 * <p>Argument: the log to write.
 */
public final class Rs2Compare {
    private Rs2Compare() {}

    private static PrintWriter out;

    public static void main(String[] args) throws Exception {
        System.setProperty("org.jboss.logging.provider", "jdk");
        Logger root = Logger.getLogger("");
        for (Handler h : root.getHandlers()) root.removeHandler(h);
        Path file = Paths.get(args[0]);
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8))) {
            out = w;
            entities();
            filters();
            mappers();
            variants();
            preconditions();
            responses();
        }
        System.out.println("rs2-compare: written to " + file.toAbsolutePath());
    }

    private static Dispatcher dispatcher(Class<?>[] resources, Class<?>[] providers) {
        Dispatcher d = MockDispatcherFactory.createDispatcher();
        for (Class<?> p : providers) d.getProviderFactory().registerProvider(p);
        for (Class<?> r : resources) d.getRegistry().addPerRequestResource(r);
        return d;
    }

    private record Req(String method, String target, String body, String[] headers) {}

    private static Req req(String method, String target, String body, String... headers) { return new Req(method, target, body, headers); }

    private static Req get(String target, String... headers) { return new Req("GET", target, null, headers); }

    private static void send(Dispatcher d, Req r) { send(d, r, ""); }

    /** The request through the dispatcher; {@code context} is the application's path, part of the base URI. */
    private static void send(Dispatcher d, Req r, String context) {
        StringBuilder line = new StringBuilder(r.method()).append(' ').append(r.target());
        for (int i = 0; i < r.headers().length; i += 2) line.append(" [").append(r.headers()[i]).append(": ").append(r.headers()[i + 1]).append(']');
        byte[] body = r.body() == null ? null : r.body().getBytes(StandardCharsets.UTF_8);
        if (body != null) line.append(" <").append(body.length).append(" bytes>");
        line.append(" -> ");
        try {
            int q = r.target().indexOf('?');
            String path = q < 0 ? r.target() : r.target().substring(0, q);
            URI full = URI.create("http://localhost" + r.target());
            MockHttpRequest m = MockHttpRequest.create(r.method(), full, URI.create("http://localhost" + context + "/"));
            for (int i = 0; i < r.headers().length; i += 2) m.header(r.headers()[i], r.headers()[i + 1]);
            if (body != null) m.content(body);
            MockHttpResponse resp = new MockHttpResponse();
            d.invoke(m, resp);
            line.append(resp.getStatus());
            MultivaluedMap<String, Object> h = resp.getOutputHeaders();
            for (Map.Entry<String, List<Object>> e : h.entrySet())
                for (Object v : e.getValue()) line.append(' ').append(e.getKey().toLowerCase()).append('=').append(v);
            byte[] bytes = resp.getOutput();
            if (bytes != null && bytes.length > 0) line.append(" | ").append(new String(bytes, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Throwable c = t;
            while (c.getCause() != null && c.getCause() != c) c = c.getCause();
            line.append("thrown ").append(t.getClass().getSimpleName()).append(": ").append(c.getClass().getSimpleName()).append(": ").append(c.getMessage());
        }
        out.print(line.toString().replace("\n", "\\n") + "\n");
    }

    private static void entities() {
        out.print("=== providers-entities\n");
        Dispatcher d = dispatcher(new Class<?>[] { Rs2.EntityResource.class },
                new Class<?>[] { Rs2.PointText.class, Rs2.PointJson.class, Rs2.ShapeWriter.class, Rs2.CircleWriter.class, Rs2.TagFirst.class, Rs2.TagSecond.class });
        send(d, get("/rs2/entities/point"));
        send(d, get("/rs2/entities/point", "Accept", "application/x-point+json"));
        send(d, get("/rs2/entities/point", "Accept", "application/*"));
        send(d, get("/rs2/entities/point", "Accept", "text/x-point;q=0.5, application/x-point+json"));
        send(d, get("/rs2/entities/point", "Accept", "text/html"));
        send(d, get("/rs2/entities/shape"));
        send(d, get("/rs2/entities/circle"));
        send(d, get("/rs2/entities/anything"));
        send(d, get("/rs2/entities/built"));
        send(d, get("/rs2/entities/built-shape"));
        send(d, get("/rs2/entities/tag"));
        send(d, get("/rs2/entities/tag-plain"));
        send(d, req("POST", "/rs2/entities/point", "3, 4", "Content-Type", "text/x-point"));
        send(d, req("POST", "/rs2/entities/point", "3", "Content-Type", "text/x-point"));
        send(d, req("POST", "/rs2/entities/point", "teapot", "Content-Type", "text/x-point"));
        send(d, req("POST", "/rs2/entities/point-any", "5,6", "Content-Type", "text/x-point"));
        send(d, req("POST", "/rs2/entities/point-any", "<p/>", "Content-Type", "application/xml"));
        send(d, req("POST", "/rs2/entities/point-any", "5,6"));
        send(d, req("POST", "/rs2/entities/number", "41", "Content-Type", "text/plain"));
        send(d, req("POST", "/rs2/entities/number", "forty-one", "Content-Type", "text/plain"));
        send(d, req("POST", "/rs2/entities/form", "b=2&a=1&b=3", "Content-Type", "application/x-www-form-urlencoded"));
        send(d, get("/rs2/entities/html"));
        send(d, get("/rs2/entities/explicit"));
        send(d, get("/rs2/entities/explicit-text"));
    }

    private static void filters() {
        out.print("=== providers-filters\n");
        Dispatcher d = dispatcher(new Class<?>[] { Rs2.FilterResource.class, Rs2.AuditedResource.class, Rs2.NewResource.class },
                new Class<?>[] { Rs2.Rewrite.class, Rs2.Guard.class, Rs2.TraceA.class, Rs2.TraceB.class, Rs2.Audit.class, Rs2.Upper.class, Rs2.Brackets.class,
                        Rs2.Trim.class, Rs2.Loudness.class });
        send(d, get("/rs2/filters/trace"));
        send(d, get("/rs2/filters/secret"));
        send(d, get("/rs2/filters/secret", "Authorization", "Basic eDp5"));
        send(d, get("/rs2/filters/audited"));
        send(d, get("/rs2/filters/accepted"));
        send(d, get("/rs2/audited"));
        send(d, req("POST", "/rs2/filters/shout", "quiet please", "Content-Type", "text/plain"));
        send(d, get("/rs2/filters/bracketed"));
        send(d, get("/rs2/filters/loud"));
        send(d, req("POST", "/rs2/filters/trimmed", "  spaced  ", "Content-Type", "text/plain"));
        send(d, get("/rs2/old/b"));
        send(d, req("POST", "/rs2/new/a", null, "X-HTTP-Method-Override", "DELETE"));
        send(d, get("/rs2/nowhere"));
        send(d, req("PUT", "/rs2/filters/trace", null));
    }

    private static void mappers() {
        out.print("=== providers-mappers\n");
        Dispatcher d = dispatcher(new Class<?>[] { Rs2.MapperResource.class },
                new Class<?>[] { Rs2.ArgumentMapper.class, Rs2.RuntimeMapper.class, Rs2.NotFoundMapper.class, Rs2.BrokenMapper.class, Rs2.NullMapper.class,
                        Rs2.Stamp.class });
        for (String p : List.of("argument", "state", "checked", "arithmetic", "null", "entity", "forbidden", "number/x", "number/3", "later"))
            send(d, get("/rs2/mappers/" + p));
        send(d, get("/rs2/mappers/missing"));
        send(d, get("/rs2/mappers/state", "Accept", "application/json"));
    }

    private static void variants() {
        out.print("=== variants\n");
        Dispatcher d = dispatcher(new Class<?>[] { Rs2.VariantResource.class }, new Class<?>[0]);
        send(d, get("/rs2/variants"));
        send(d, get("/rs2/variants", "Accept", "application/json", "Accept-Language", "de"));
        send(d, get("/rs2/variants", "Accept", "text/plain;q=0.5, application/json;q=0.4", "Accept-Language", "fr, de-CH;q=0.5"));
        send(d, get("/rs2/variants", "Accept-Language", "fr, de;q=0.5"));
        send(d, get("/rs2/variants", "Accept", "image/png"));
        send(d, get("/rs2/variants", "Accept-Language", "fr"));
    }

    private static void preconditions() {
        out.print("=== preconditions\n");
        Dispatcher d = dispatcher(new Class<?>[] { Rs2.DocResource.class }, new Class<?>[0]);
        send(d, get("/rs2/doc"));
        send(d, get("/rs2/doc", "If-None-Match", "\"v1\""));
        send(d, get("/rs2/doc", "If-None-Match", "W/\"v1\""));
        send(d, get("/rs2/doc", "If-None-Match", "\"v2\", \"v3\""));
        send(d, get("/rs2/doc", "If-None-Match", "*"));
        send(d, get("/rs2/doc", "If-Match", "\"v2\""));
        send(d, get("/rs2/doc", "If-Match", "\"v1\""));
        send(d, get("/rs2/doc", "If-Modified-Since", "Wed, 15 Nov 2023 00:00:00 GMT"));
        send(d, get("/rs2/doc", "If-Modified-Since", "Mon, 13 Nov 2023 00:00:00 GMT"));
        send(d, get("/rs2/doc", "If-Unmodified-Since", "Mon, 13 Nov 2023 00:00:00 GMT"));
        send(d, get("/rs2/doc", "If-None-Match", "\"v2\"", "If-Modified-Since", "Wed, 15 Nov 2023 00:00:00 GMT"));
        send(d, req("PUT", "/rs2/doc", "new", "Content-Type", "text/plain", "If-Match", "\"v1\""));
        send(d, req("PUT", "/rs2/doc", "new", "Content-Type", "text/plain", "If-Match", "W/\"v1\""));
        send(d, req("PUT", "/rs2/doc", "new", "Content-Type", "text/plain", "If-None-Match", "*"));
        send(d, req("DELETE", "/rs2/doc/gone", null));
        send(d, req("DELETE", "/rs2/doc/gone", null, "If-Match", "*"));
    }

    private static void responses() {
        out.print("=== response-builder\n");
        Dispatcher d = dispatcher(new Class<?>[] { Rs2.ItemResource.class }, new Class<?>[0]);
        for (String p : List.of("", "/rooted", "/absolute", "/header")) send(d, req("POST", "/svc/rs2/items" + p, null), "/svc");
        send(d, get("/svc/rs2/items/3"), "/svc");
        send(d, get("/svc/rs2/items/template"), "/svc");
    }
}
