package rc.rs6;

import jakarta.annotation.Priority;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.CookieParam;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.Encoded;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.MatrixParam;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.AsyncResponse;
import jakarta.ws.rs.container.Suspended;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.MessageBodyReader;
import jakarta.ws.rs.ext.ParamConverter;
import jakarta.ws.rs.ext.ParamConverterProvider;
import jakarta.ws.rs.ext.Provider;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * RS6's corpus (docs/rs6/report.md): the resource classes of server-tests' scenarios that RS0 and RS2 did not compare
 * (Resources.scala: resources, negotiation, shadowing, parameters-converted, parameters-bean, constructor, results,
 * exceptions, body; Rs3.scala: async-response, streams; Rs6.scala: rs6-readers), with Jakarta's annotations. A Scala
 * {@code Option} is a value that may be {@code null}, a {@code Seq} a {@code List}, a {@code Future} a
 * {@code CompletionStage}, a Scala object a value no writer writes. Every entity is the same text as the Scala side's.
 */
public final class Rs6 {
    private Rs6() {}

    static String or(Object v) { return v == null ? "-" : v.toString(); }

    static String join(List<?> values, String separator) {
        if (values == null) return "";
        StringBuilder b = new StringBuilder();
        for (Object v : values) {
            if (b.length() > 0) b.append(separator);
            b.append(v);
        }
        return b.toString();
    }

    // --- 3.3, 3.7, 7.1, 7.5

    /** A value no writer writes, as the Scala side's object {@code Widgets}. */
    public static final class Unwritable {}

    @Path("widgets")
    public static class Widgets {
        static String updated = "";

        @GET public String list(@QueryParam("page") Integer page, @QueryParam("tag") List<String> tags, @QueryParam("limit") @DefaultValue("10") int limit) {
            return "list page=" + or(page) + " tags=" + join(tags, ",") + " limit=" + limit;
        }

        @GET @Path("{id}") @Produces("text/plain") public String get(@PathParam("id") int id) { return "widget " + id; }

        @GET @Path("{id}/name") @Produces("text/plain") public String name(@PathParam("id") int id) { return id == 1 ? "one" : null; }

        @POST @Consumes("text/plain") public Response create(String body) { return Response.status(201).header("Location", "widgets/" + body.length()).build(); }

        @PUT @Path("{id}") @Consumes("text/plain") public void update(@PathParam("id") int id, String body) { updated = id + "=" + body; }

        @DELETE @Path("{id}") public void delete(@PathParam("id") int id) { if (id != 1) throw new NotFoundException(); }

        @GET @Path("count") public int count() { return 3; }

        @GET @Path("ratio") public BigDecimal ratio() { return new BigDecimal("0.5"); }

        @GET @Path("flag") public boolean flag() { return true; }

        @GET @Path("bytes") @Produces("application/octet-stream") public byte[] bytes() { return new byte[] { 1, 2, 3 }; }

        @GET @Path("json") @Produces({ "application/json", "text/plain" }) public String json() { return "{\"a\":1}"; }

        @GET @Path("plain") public String plain() { return "text"; }

        @GET @Path("any") public Object any(@QueryParam("kind") String kind) {
            if ("int".equals(kind)) return 7;
            if ("text".equals(kind)) return "seven";
            return new Unwritable();
        }
    }

    // --- 6, C33

    @Path("users/{id}")
    public static class UserResource {
        @GET public String get(@PathParam("id") String id) { return "user " + id; }

        @GET @Path("settings") public String settings(@PathParam("id") String id) { return "settings " + id; }
    }

    @Path("users")
    public static class UsersResource {
        @GET public String list() { return "users"; }

        @GET @Path("{id}/profile") public String profile(@PathParam("id") String id) { return "profile " + id; }
    }

    // --- 7.2: converted strings

    public static final class Slug {
        final String text;

        public Slug(String text) { this.text = text; }

        @Override public String toString() { return "Slug(" + text + ")"; }
    }

    public static final class Code {
        final String text;

        private Code(String text) { this.text = text; }

        public static Code valueOf(String s) { return new Code(s.toUpperCase()); }

        @Override public String toString() { return "Code(" + text + ")"; }
    }

    /** This project's addition: a static {@code parse}, which Jakarta does not name. */
    public static final class Span {
        final int from;
        final int to;

        private Span(int from, int to) {
            this.from = from;
            this.to = to;
        }

        public static Span parse(String s) {
            int dash = s.indexOf('-');
            if (dash < 0) throw new IllegalArgumentException("no dash in " + s);
            return new Span(Integer.parseInt(s.substring(0, dash)), Integer.parseInt(s.substring(dash + 1)));
        }

        @Override public String toString() { return "Span(" + from + ".." + to + ")"; }
    }

    public enum Color { Red, Green }

    public enum Size {
        Small, Large;

        public static Size fromString(String s) { return s.equalsIgnoreCase("s") ? Small : Large; }
    }

    public static final class Money {
        final long cents;

        Money(long cents) { this.cents = cents; }

        @Override public String toString() { return "Money(" + cents + ")"; }
    }

    @Provider @Priority(100)
    public static class MoneyConverters implements ParamConverterProvider {
        @SuppressWarnings("unchecked")
        @Override public <T> ParamConverter<T> getConverter(Class<T> raw, Type type, Annotation[] annotations) {
            if (raw != Money.class) return null;
            return (ParamConverter<T>) new ParamConverter<Money>() {
                @Override public Money fromString(String value) {
                    if ("free".equals(value)) throw new WebApplicationException(Response.status(402).entity("pay first").type("text/plain").build());
                    if (!value.endsWith("EUR")) throw new IllegalArgumentException("no currency in " + value);
                    return new Money(new BigDecimal(value.substring(0, value.length() - 3)).multiply(new BigDecimal(100)).longValueExact());
                }

                @Override public String toString(Money value) { return value.cents / 100 + "EUR"; }
            };
        }
    }

    @Provider @Priority(200)
    public static class OtherMoneyConverters implements ParamConverterProvider {
        @SuppressWarnings("unchecked")
        @Override public <T> ParamConverter<T> getConverter(Class<T> raw, Type type, Annotation[] annotations) {
            if (raw != Money.class) return null;
            return (ParamConverter<T>) new ParamConverter<Object>() {
                @Override public Object fromString(String value) { throw new IllegalStateException("the later provider was asked"); }

                @Override public String toString(Object value) { return ""; }
            };
        }
    }

    @Path("params")
    public static class Params {
        @GET @Path("path/{n}/{l}/{u}/{s}") public String path(@PathParam("n") int n, @PathParam("l") long l, @PathParam("u") UUID u, @PathParam("s") String s) {
            return "n=" + n + " l=" + l + " u=" + u + " s=" + s;
        }

        @GET @Path("encoded/{s}") public String encoded(@PathParam("s") String s, @Encoded @PathParam("s") String raw, @QueryParam("q") String q,
                @Encoded @QueryParam("q") String rawQ) {
            return "s=" + s + " raw=" + raw + " q=" + or(q) + " rawQ=" + or(rawQ);
        }

        @GET @Path("query") public String query(@QueryParam("n") Integer n, @QueryParam("t") List<String> list, @QueryParam("t") SortedSet<String> set,
                @QueryParam("t") List<String> vector, @QueryParam("d") @DefaultValue("x y") String d, @QueryParam("b") Boolean b,
                @QueryParam("c") Character c, @QueryParam("big") BigDecimal big) {
            return "n=" + or(n) + " list=" + join(list, ",") + " set=" + join(set == null ? null : List.copyOf(set), ",") + " vector=" + join(vector, ",")
                    + " d=" + d + " b=" + or(b) + " c=" + or(c) + " big=" + or(big);
        }

        @GET @Path("required") public String required(@QueryParam("n") int n) { return "n=" + n; }

        @GET @Path("header") public String header(@HeaderParam("X-Count") int count, @HeaderParam("X-Tag") List<String> tags, @HeaderParam("X-None") String none) {
            return "count=" + count + " tags=" + join(tags, "|") + " none=" + or(none);
        }

        @GET @Path("cookie") public String cookie(@CookieParam("session") String session, @CookieParam("theme") Cookie theme, @CookieParam("n") Integer n,
                @CookieParam("other") Cookie other) {
            return "session=" + session + " theme=" + (theme == null ? null : theme.getValue()) + " path=" + (theme == null ? "-" : or(theme.getPath()))
                    + " n=" + or(n) + " other=" + (other == null ? "-" : other.getValue());
        }

        @GET @Path("matrix/{name}") public String matrix(@PathParam("name") String name, @MatrixParam("color") String color, @MatrixParam("n") List<Integer> n) {
            return "name=" + name + " color=" + or(color) + " n=" + join(n, ",");
        }

        @POST @Path("form") @Consumes("application/x-www-form-urlencoded") public String form(@FormParam("name") String name, @FormParam("n") Integer n,
                @FormParam("t") List<String> tags) {
            return "name=" + name + " n=" + or(n) + " tags=" + join(tags, ",");
        }

        @GET @Path("money") public String money(@QueryParam("price") Money price) { return "price=" + price; }
    }

    /** The Scala side's {@code Params.described}, in a class of its own: RESTEasy may refuse {@code Span}. */
    @Path("params/described")
    public static class Described {
        @GET public String described(@QueryParam("slug") Slug slug, @QueryParam("code") Code code, @QueryParam("span") Span span, @QueryParam("color") Color color,
                @QueryParam("size") Size size) {
            return "slug=" + or(slug) + " code=" + or(code) + " span=" + or(span) + " color=" + or(color) + " size=" + or(size);
        }
    }

    // --- 7.2: bean parameters

    public static class Search {
        @QueryParam("q") public String q;
        @QueryParam("page") @DefaultValue("1") public int page;
        @HeaderParam("X-Trace") public String trace;
        @QueryParam("sort") public List<String> sort;
    }

    @Path("beans")
    public static class Beans {
        @GET public String search(@BeanParam Search search) {
            return "q=" + or(search.q) + " page=" + search.page + " trace=" + or(search.trace) + " sort=" + join(search.sort, ",");
        }
    }

    // --- 9.3

    @Path("made/{id}")
    public static class Made {
        static int count = 0;

        final int id;
        final Boolean verbose;
        final UriInfo uri;

        public Made(@PathParam("id") int id, @QueryParam("v") Boolean verbose, @Context UriInfo uri) {
            this.id = id;
            this.verbose = verbose;
            this.uri = uri;
            count++;
        }

        @GET public String get() { return "made " + id + " verbose=" + or(verbose) + " path=" + uri.getPath() + " instances=" + count; }
    }

    // --- 7.5, 7.6

    @Path("results")
    public static class ResultsResource {
        @GET @Path("unit") public void unit() {}

        @GET @Path("none") public String none() { return null; }

        @GET @Path("some") @Produces("text/plain") public String some() { return "here"; }

        @GET @Path("response") public Response response() { return Response.accepted("accepted").header("x-kind", "response").build(); }

        @GET @Path("typed") public Response typed() { return Response.ok("<p/>", "text/html").build(); }

        @GET @Path("now") @Produces("text/plain") public CompletionStage<String> now() { return CompletableFuture.completedFuture("now"); }

        @GET @Path("later-none") public CompletionStage<String> laterNone() { return CompletableFuture.completedFuture(null); }

        @GET @Path("failed") public CompletionStage<String> failed() { return CompletableFuture.failedFuture(new ForbiddenException()); }

        @GET @Path("broken") public CompletionStage<String> broken() { return CompletableFuture.failedFuture(new IllegalStateException("broken")); }

        @GET @Path("null") public String nullValue() { return null; }

        @GET @Path("not-found") public String notFound() { throw new NotFoundException("no such thing"); }

        @GET @Path("with-entity") public String withEntity() {
            throw new WebApplicationException(Response.status(409).entity("conflict!").type("text/plain").build());
        }

        @GET @Path("crash") public String crash() { throw new IllegalStateException("crash"); }
    }

    // --- 7.3

    @Path("body")
    public static class BodyResource {
        @POST @Path("text") public String text(String body) { return body.length() + " chars: " + body; }

        @POST @Path("bytes") public String bytes(byte[] body) { return body.length + " bytes"; }
    }

    // --- 8.1: AsyncResponse

    @Path("rs3/async")
    public static class AsyncResource {
        static final Map<String, AsyncResponse> pending = new ConcurrentHashMap<>();
        static volatile boolean extended = false;

        @GET @Path("{name}") public void get(@PathParam("name") String name, @Suspended AsyncResponse response) {
            pending.put(name, response);
            switch (name) {
                case "now" -> response.resume("resumed by the method itself");
                case "timeout" -> response.setTimeout(100, TimeUnit.MILLISECONDS);
                case "handled" -> {
                    response.setTimeout(100, TimeUnit.MILLISECONDS);
                    response.setTimeoutHandler(r -> r.resume("the handler answered after the timeout"));
                }
                case "extended" -> {
                    response.setTimeout(100, TimeUnit.MILLISECONDS);
                    response.setTimeoutHandler(r -> {
                        if (!extended) {
                            extended = true;
                            r.setTimeout(50, TimeUnit.MILLISECONDS);
                        }
                    });
                }
                case "throws" -> throw new IllegalStateException("thrown before an answer");
                default -> {}
            }
        }
    }

    // --- 8.3: streams

    static void write(OutputStream out, String text) throws IOException { out.write(text.getBytes(StandardCharsets.UTF_8)); }

    @Path("rs3/streams")
    public static class StreamResource {
        @GET @Path("small") public StreamingOutput small() { return out -> write(out, "small"); }

        @GET @Path("large") public StreamingOutput large() {
            return out -> {
                for (int i = 1; i <= 5; i++) write(out, "part " + i + "; ");
            };
        }

        @GET @Path("fails-early") public StreamingOutput failsEarly() {
            return out -> {
                write(out, "x");
                throw new IllegalStateException("failed before the commit");
            };
        }

        @GET @Path("fails-late") public StreamingOutput failsLate() {
            return out -> {
                for (int i = 1; i <= 3; i++) write(out, "part " + i + "; ");
                throw new IllegalStateException("failed after the commit");
            };
        }

        @GET @Path("text") @Produces("text/plain") public String text() { return "a text longer than the buffer of the test"; }
    }

    // --- RS6, F-RS5-1: a reader's exception and the exception mappers

    public static final class Note {
        final String text;

        Note(String text) { this.text = text; }
    }

    /** What the reader of notes throws for a note it refuses; {@link RefusedMapper} maps it. */
    public static final class RefusedNote extends RuntimeException {
        public RefusedNote(String message) { super(message); }
    }

    @Provider @Consumes("text/x-note")
    public static class NoteReader implements MessageBodyReader<Note> {
        @Override public boolean isReadable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) { return type == Note.class; }

        @Override public Note readFrom(Class<Note> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, String> headers,
                InputStream in) throws IOException {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            switch (text) {
                case "refused" -> throw new RefusedNote("a refused note");
                case "unprocessable" -> throw new WebApplicationException(Response.status(422).entity("not a note").type("text/plain").build());
                case "broken" -> throw new IllegalArgumentException("a broken note");
                case "io" -> throw new IOException("the note stopped");
                default -> {
                    return new Note(text);
                }
            }
        }
    }

    @Provider
    public static class RefusedMapper implements ExceptionMapper<RefusedNote> {
        @Override public Response toResponse(RefusedNote e) { return Response.status(409).entity("mapped: " + e.getMessage()).type("text/plain").build(); }
    }

    @Path("rs6/notes")
    public static class NoteResource {
        @POST @Consumes("text/x-note") @Produces("text/plain") public String post(Note note) { return "note " + note.text; }
    }
}
