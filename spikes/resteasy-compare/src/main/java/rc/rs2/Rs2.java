package rc.rs2;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.NameBinding;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.DynamicFeature;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.CacheControl;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.FeatureContext;
import jakarta.ws.rs.core.Form;
import jakarta.ws.rs.core.GenericEntity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.core.Variant;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.MessageBodyReader;
import jakarta.ws.rs.ext.MessageBodyWriter;
import jakarta.ws.rs.ext.ReaderInterceptor;
import jakarta.ws.rs.ext.ReaderInterceptorContext;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Type;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * RS2's conformance resources and providers (server-tests/src/main/scala/.../Rs2.scala) in Jakarta REST's own Java
 * form, for RESTEasy 7.0.5: the same paths, the same providers, the same answers where the two runtimes agree.
 */
public final class Rs2 {
    private Rs2() {}

    static void text(OutputStream out, String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }

    static String read(InputStream in, MediaType mediaType) throws IOException {
        String cs = mediaType == null ? null : mediaType.getParameters().get("charset");
        return new String(in.readAllBytes(), cs == null ? StandardCharsets.UTF_8 : java.nio.charset.Charset.forName(cs));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Entities and their providers

    public record Point(int x, int y) {}

    public static class Shape {
        public final String name;
        public Shape(String name) { this.name = name; }
    }

    public static final class Circle extends Shape {
        public final int radius;
        public Circle(int radius) { super("circle"); this.radius = radius; }
    }

    public record Tag(String value) {}

    @Retention(RetentionPolicy.RUNTIME) @Target({ ElementType.METHOD, ElementType.TYPE })
    public @interface Plain {}

    @Consumes("text/x-point") @Produces("text/x-point")
    public static class PointText implements MessageBodyReader<Point>, MessageBodyWriter<Point> {
        public boolean isReadable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) { return type == Point.class; }

        public Point readFrom(Class<Point> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, String> headers,
                InputStream in) throws IOException {
            String s = read(in, mediaType);
            if (s.equals("teapot")) throw new WebApplicationException(418);
            String[] p = s.split(",");
            if (p.length != 2) throw new IllegalArgumentException("'" + s + "' is no point");
            return new Point(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()));
        }

        public boolean isWriteable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) { return type == Point.class; }

        public void writeTo(Point p, Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, Object> headers,
                OutputStream out) throws IOException {
            text(out, p.x() + "," + p.y());
        }
    }

    @Produces("application/x-point+json")
    public static class PointJson implements MessageBodyWriter<Point> {
        public boolean isWriteable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) { return type == Point.class; }

        public void writeTo(Point p, Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, Object> headers,
                OutputStream out) throws IOException {
            headers.putSingle("X-Writer", "PointJson");
            text(out, "{\"x\":" + p.x() + ",\"y\":" + p.y() + "}");
        }
    }

    public static class ShapeWriter implements MessageBodyWriter<Shape> {
        public boolean isWriteable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) { return Shape.class.isAssignableFrom(type); }

        public void writeTo(Shape s, Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, Object> headers,
                OutputStream out) throws IOException {
            text(out, "shape " + s.name);
        }
    }

    public static class CircleWriter implements MessageBodyWriter<Circle> {
        public boolean isWriteable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) { return Circle.class.isAssignableFrom(type); }

        public void writeTo(Circle c, Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, Object> headers,
                OutputStream out) throws IOException {
            text(out, "circle r=" + c.radius);
        }
    }

    @Priority(100)
    public static class TagFirst implements MessageBodyWriter<Tag> {
        public boolean isWriteable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) {
            if (type != Tag.class) return false;
            for (Annotation a : annotations) if (a instanceof Plain) return false;
            return true;
        }

        public void writeTo(Tag t, Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, Object> headers,
                OutputStream out) throws IOException {
            text(out, "first " + t.value());
        }
    }

    public static class TagSecond implements MessageBodyWriter<Tag> {
        public boolean isWriteable(Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType) { return type == Tag.class; }

        public void writeTo(Tag t, Class<?> type, Type generic, Annotation[] annotations, MediaType mediaType, MultivaluedMap<String, Object> headers,
                OutputStream out) throws IOException {
            text(out, "second " + t.value());
        }
    }

    @Path("rs2/entities")
    public static class EntityResource {
        @GET @Path("point") public Point point() { return new Point(1, 2); }
        @GET @Path("shape") public Shape shape() { return new Circle(2); }
        @GET @Path("circle") public Circle circle() { return new Circle(3); }
        @GET @Path("anything") public Object anything() { return new Circle(4); }
        @GET @Path("built") public Response built() { return Response.ok(new Circle(5)).build(); }
        @GET @Path("built-shape") public Response builtShape() { return Response.ok(new GenericEntity<Shape>(new Circle(6), Shape.class)).build(); }
        @GET @Path("tag") public Tag tag() { return new Tag("t"); }
        @GET @Path("tag-plain") @Plain public Tag tagPlain() { return new Tag("p"); }
        @POST @Path("point") @Consumes("text/x-point") public int add(Point p) { return p.x() + p.y(); }
        @POST @Path("point-any") public String addAny(Point p) { return p.x() + "+" + p.y(); }
        @POST @Path("number") public int number(int n) { return n + 1; }

        @POST @Path("form") public String form(Form f) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, List<String>> e : new TreeMap<>(f.asMap()).entrySet()) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(e.getKey()).append('=').append(String.join("|", e.getValue()));
            }
            return sb.toString();
        }

        @GET @Path("html") @Produces("text/html") public String html() { return "<b/>"; }
        @GET @Path("explicit") public Response explicit() { return Response.ok("a,b", "text/csv").build(); }
        @GET @Path("explicit-text") public Response explicitText() { return Response.ok("plain", "text/plain").build(); }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Filters and interceptors

    @NameBinding @Retention(RetentionPolicy.RUNTIME) @Target({ ElementType.METHOD, ElementType.TYPE }) public @interface Audited {}
    @NameBinding @Retention(RetentionPolicy.RUNTIME) @Target({ ElementType.METHOD, ElementType.TYPE }) public @interface Shout {}
    @NameBinding @Retention(RetentionPolicy.RUNTIME) @Target({ ElementType.METHOD, ElementType.TYPE }) public @interface Bracketed {}
    @NameBinding @Retention(RetentionPolicy.RUNTIME) @Target({ ElementType.METHOD, ElementType.TYPE }) public @interface Trimmed {}

    @PreMatching
    public static class Rewrite implements ContainerRequestFilter {
        public void filter(ContainerRequestContext c) {
            String m = c.getHeaderString("X-HTTP-Method-Override");
            if (m != null) c.setMethod(m);
            String p = c.getUriInfo().getPath();
            if (p.startsWith("/")) p = p.substring(1);
            if (p.startsWith("rs2/old/")) c.setRequestUri(URI.create("rs2/new/" + p.substring("rs2/old/".length())));
        }
    }

    @Priority(1000)
    public static class Guard implements ContainerRequestFilter {
        public void filter(ContainerRequestContext c) {
            if (c.getUriInfo().getPath().contains("secret") && c.getHeaderString("Authorization") == null)
                c.abortWith(Response.status(401).entity("who are you?").type("text/plain").build());
        }
    }

    @Priority(2000)
    public static class TraceA implements ContainerRequestFilter, ContainerResponseFilter {
        public void filter(ContainerRequestContext c) { c.getHeaders().add("X-Trace-In", "A"); }
        public void filter(ContainerRequestContext c, ContainerResponseContext r) { r.getHeaders().add("X-Trace", "A"); }
    }

    @Priority(3000)
    public static class TraceB implements ContainerRequestFilter, ContainerResponseFilter {
        public void filter(ContainerRequestContext c) { c.getHeaders().add("X-Trace-In", "B"); }
        public void filter(ContainerRequestContext c, ContainerResponseContext r) { r.getHeaders().add("X-Trace", "B"); }
    }

    @Audited
    public static class Audit implements ContainerResponseFilter {
        public void filter(ContainerRequestContext c, ContainerResponseContext r) {
            r.getHeaders().putSingle("X-Audited", c.getMethod() + " " + r.getStatus());
            if (r.getStatus() == 202) {
                r.setStatus(200);
                r.setEntity("audited: " + r.getEntity());
            }
        }
    }

    @Shout
    public static class Upper implements ContainerRequestFilter {
        public void filter(ContainerRequestContext c) throws IOException {
            if (c.hasEntity()) {
                String s = read(c.getEntityStream(), c.getMediaType());
                c.setEntityStream(new ByteArrayInputStream(s.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
            }
        }
    }

    @Bracketed
    public static class Brackets implements WriterInterceptor {
        public void aroundWriteTo(WriterInterceptorContext c) throws IOException {
            c.getOutputStream().write('[');
            c.proceed();
            c.getOutputStream().write(']');
        }
    }

    @Trimmed
    public static class Trim implements ReaderInterceptor {
        public Object aroundReadFrom(ReaderInterceptorContext c) throws IOException {
            Object o = c.proceed();
            return o instanceof String s ? s.trim() : o;
        }
    }

    public static final class UpperStream extends OutputStream {
        private final OutputStream inner;
        UpperStream(OutputStream inner) { this.inner = inner; }
        public void write(int b) throws IOException { inner.write(Character.toUpperCase((char) b)); }
        public void close() throws IOException { inner.close(); }
    }

    public static final class Loud implements WriterInterceptor {
        public void aroundWriteTo(WriterInterceptorContext c) throws IOException {
            c.setOutputStream(new UpperStream(c.getOutputStream()));
            c.proceed();
        }
    }

    public static final class Named implements ContainerResponseFilter {
        private final String name;
        Named(String name) { this.name = name; }
        public void filter(ContainerRequestContext c, ContainerResponseContext r) { r.getHeaders().putSingle("X-Dynamic", name); }
    }

    public static class Loudness implements DynamicFeature {
        public void configure(ResourceInfo info, FeatureContext context) {
            if (info.getResourceMethod().getName().startsWith("loud")) {
                context.register(new Loud());
                context.register(new Named(info.getResourceMethod().getName()));
            }
        }
    }

    @Path("rs2/filters")
    public static class FilterResource {
        @GET @Path("trace") public String trace(@HeaderParam("X-Trace-In") List<String> in) { return "in " + String.join(",", in); }
        @GET @Path("secret") public String secret() { return "the secret"; }
        @GET @Path("audited") @Audited public String audited() { return "audited"; }
        @GET @Path("accepted") @Audited public Response accepted() { return Response.status(202).entity("later").build(); }
        @POST @Path("shout") @Shout @Consumes("text/plain") public String shout(String body) { return body; }
        @GET @Path("bracketed") @Bracketed public String bracketed() { return "inside"; }
        @GET @Path("loud") public String loudly() { return "quiet words"; }
        @POST @Path("trimmed") @Trimmed @Consumes("text/plain") public String trimmed(String body) { return "[" + body + "]"; }
    }

    @Path("rs2/audited") @Audited
    public static class AuditedResource {
        @GET public String get() { return "every method audited"; }
    }

    @Path("rs2/new")
    public static class NewResource {
        @GET @Path("{x}") public String get(@PathParam("x") String x, @Context UriInfo uri) { return "new " + x + " at " + uri.getPath().replaceFirst("^/", ""); }
        @DELETE @Path("{x}") public String delete(@PathParam("x") String x) { return "deleted " + x; }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Exception mappers

    public static class ArgumentMapper implements ExceptionMapper<IllegalArgumentException> {
        public Response toResponse(IllegalArgumentException e) { return Response.status(400).entity("bad argument: " + e.getMessage()).type("text/plain").build(); }
    }

    public static class RuntimeMapper implements ExceptionMapper<RuntimeException> {
        public Response toResponse(RuntimeException e) { return Response.status(500).entity("runtime: " + e.getClass().getSimpleName()).build(); }
    }

    public static class NotFoundMapper implements ExceptionMapper<NotFoundException> {
        public Response toResponse(NotFoundException e) { return Response.status(404).entity("nothing here").type("text/plain").build(); }
    }

    public static class BrokenMapper implements ExceptionMapper<ArithmeticException> {
        public Response toResponse(ArithmeticException e) { throw new IllegalStateException("the mapper broke"); }
    }

    public static class NullMapper implements ExceptionMapper<UnsupportedOperationException> {
        public Response toResponse(UnsupportedOperationException e) { return null; }
    }

    public static class Stamp implements ContainerResponseFilter {
        public void filter(ContainerRequestContext c, ContainerResponseContext r) { r.getHeaders().putSingle("X-Stamp", String.valueOf(r.getStatus())); }
    }

    @Path("rs2/mappers")
    public static class MapperResource {
        @GET @Path("argument") public String argument() { throw new IllegalArgumentException("no"); }
        @GET @Path("state") public String state() { throw new IllegalStateException("off"); }
        @GET @Path("checked") public String checked() throws IOException { throw new IOException("disk"); }
        @GET @Path("arithmetic") public String arithmetic() { throw new ArithmeticException("zero"); }
        @GET @Path("null") public String nothing() { throw new UnsupportedOperationException("none"); }
        @GET @Path("entity") public String entity() { throw new WebApplicationException(Response.status(409).entity("taken").type("text/plain").build()); }
        @GET @Path("forbidden") public String forbidden() { throw new ForbiddenException(); }
        @GET @Path("number/{n}") public String number(@PathParam("n") int n) { return "number " + n; }
        @GET @Path("later") public CompletionStage<String> later() { return CompletableFuture.failedFuture(new IllegalArgumentException("later")); }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Variants, preconditions, responses and URIs

    @Path("rs2/variants")
    public static class VariantResource {
        private static final List<Variant> ALL = Variant.mediaTypes(MediaType.TEXT_PLAIN_TYPE, MediaType.APPLICATION_JSON_TYPE)
                .languages(Locale.forLanguageTag("en"), Locale.forLanguageTag("de")).add().build();

        @GET public Response get(@Context Request request) {
            Variant v = request.selectVariant(ALL);
            if (v == null) return Response.notAcceptable(ALL).build();
            return Response.ok(v.getMediaType() + " " + v.getLanguageString(), v).build();
        }
    }

    public static final long MODIFIED = 1700000000000L;

    @Path("rs2/doc")
    public static class DocResource {
        @GET public Response get(@Context Request request) {
            Response.ResponseBuilder b = request.evaluatePreconditions(new Date(MODIFIED), new EntityTag("v1"));
            if (b != null) return b.build();
            return Response.ok("doc").tag(new EntityTag("v1")).lastModified(new Date(MODIFIED)).build();
        }

        @PUT @Consumes("text/plain") public Response put(@Context Request request, String body) {
            Response.ResponseBuilder b = request.evaluatePreconditions(new EntityTag("v1"));
            return b == null ? Response.noContent().build() : b.build();
        }

        @DELETE @Path("gone") public Response deleteGone(@Context Request request) {
            Response.ResponseBuilder b = request.evaluatePreconditions();
            return b == null ? Response.noContent().build() : b.build();
        }
    }

    @Path("rs2/items")
    public static class ItemResource {
        @POST public Response create() { return Response.created(UriBuilder.fromPath("rs2/items/{id}").build(5)).build(); }
        @POST @Path("rooted") public Response rooted() { return Response.created(URI.create("/rs2/items/6")).build(); }
        @POST @Path("absolute") public Response absolute() { return Response.created(URI.create("http://other.example/items/7")).build(); }
        @POST @Path("header") public Response header() { return Response.status(201).header("Location", "rs2/items/8").build(); }

        @GET @Path("{id}") public Response get(@PathParam("id") int id, @Context UriInfo uri) {
            return Response.ok("item " + id)
                    .header("X-Self", uri.getBaseUriBuilder().path("rs2/items/{id}").queryParam("v", 1, 2).build(id))
                    .cacheControl(CacheControl.valueOf("no-cache, max-age=60"))
                    .language("de-CH")
                    .build();
        }

        @GET @Path("template") public String template() {
            return UriBuilder.fromUri("http://example.com/{a}/x").path("{b}").queryParam("q", "{c}").resolveTemplate("a", "one two")
                    .buildFromMap(Map.of("b", "b/c", "c", "&")).toString();
        }
    }
}
