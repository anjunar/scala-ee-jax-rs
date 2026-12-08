package rc.client;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.CookieParam;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.MatrixParam;
import jakarta.ws.rs.OPTIONS;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.client.jaxrs.ResteasyWebTarget;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Logger;

/**
 * CL2's comparison of proxies (docs/ARCHITECTURE.md 18.3, docs/rs6/report.md 2.2): the traits of
 * spikes/client-compare as RESTEasy 7.0.5's proxies over Java interfaces, with its default engine (Apache HttpClient)
 * and Jackson, called in the same order against client-record.mjs, which writes what arrives. A Scala {@code Option}
 * is a value that may be {@code null}, a {@code Seq} a {@code List}, a {@code Future} the plain result; the
 * cancellation parameter of {@code slow} has no counterpart.
 *
 * <p>Argument: the recorder's address.
 */
public final class ClientCompare {
    private ClientCompare() {}

    public static final class BlogPost {
        public String id = "";
        public String title = "";
        public List<String> tags = List.of();
        public int version;

        public BlogPost() {}

        BlogPost(String id, String title, List<String> tags, int version) {
            this.id = id;
            this.title = title;
            this.tags = tags;
            this.version = version;
        }
    }

    @Path("/service/posts")
    public interface BlogPostApi {
        @GET @Path("/{id}") @Produces("application/json")
        BlogPost read(@PathParam("id") String id);

        @GET @Produces("application/json")
        List<BlogPost> list(@QueryParam("limit") int limit, @QueryParam("tag") String tag);

        @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json")
        BlogPost update(@PathParam("id") String id, BlogPost post);

        @DELETE @Path("/{id}")
        void delete(@PathParam("id") String id);

        @GET @Path("/{id}")
        Response raw(@PathParam("id") String id);
    }

    @Path("/service")
    public interface EchoApi {
        @POST @Path("/echo") @Consumes("text/plain") @Produces("application/json")
        String echo(@HeaderParam("X-Token") String token, @QueryParam("q") List<String> q, String body);

        @GET @Path("/slow") @Produces("text/plain")
        String slow(@QueryParam("ms") int ms);

        @POST @Path("/echo") @Produces("application/json")
        String form(@FormParam("name") String name, @FormParam("tag") List<String> tags, @FormParam("note") String note);

        // The array form: RESTEasy's proxies refuse a comma list in one string (see CommaApi), which Jakarta REST allows.
        @POST @Path("/echo") @Consumes({"text/plain;charset=UTF-8", "application/json"}) @Produces({"application/json", "text/plain"})
        String listed(String body);
    }

    /** The comma list in one string, as this project's trait has it: RESTEasy's proxy builder refuses it. */
    @Path("/service")
    public interface CommaApi {
        @POST @Path("/echo") @Consumes("text/plain;charset=UTF-8, application/json") @Produces("application/json, text/plain")
        String listed(String body);
    }

    @Path("/service/more")
    public interface MoreApi {
        @GET @Path("/{a}/{b}") @Produces("text/plain")
        String two(@PathParam("a") String a, @PathParam("b") int b);

        @GET @Path("/bare")
        Response bare();

        @POST @Path("/json") @Produces("text/plain")
        String json(BlogPost post);

        @POST @Path("/bytes") @Consumes("application/octet-stream") @Produces("text/plain")
        String bytes(byte[] body);

        @GET @Path("/headers") @Produces("text/plain")
        String headers(@HeaderParam("X-A") List<String> a, @HeaderParam("X-B") String b);

        @GET @Path("/cookies") @Produces("text/plain")
        String cookies(@CookieParam("session") String session, @CookieParam("theme") String theme);

        @GET @Path("/matrix") @Produces("text/plain")
        String matrix(@MatrixParam("color") String color, @MatrixParam("size") List<String> size);

        @GET @Path("/{id}/matrix") @Produces("text/plain")
        String matrixAfter(@PathParam("id") String id, @MatrixParam("color") String color);

        @PATCH @Path("/patch") @Consumes("text/plain") @Produces("text/plain")
        String patch(String body);

        @HEAD @Path("/head")
        Response head();

        @OPTIONS @Path("/options")
        Response options();
    }

    @Path("/service/class") @Produces("text/plain") @Consumes("text/plain")
    public interface ClassApi {
        @POST
        String post(String body);
    }

    private static final HttpClient http = HttpClient.newHttpClient();
    private static String base;

    private static void control(String path) throws Exception {
        http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(), HttpResponse.BodyHandlers.discarding());
    }

    /** One call, announced to the recorder; what it answers is not compared, and a failure only printed. */
    private static void call(String name, Supplier<Object> f) throws Exception {
        control("/__case/" + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20"));
        try {
            Object r = f.get();
            if (r instanceof Response response) response.close();
        } catch (RuntimeException e) {
            System.out.println(name + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("org.jboss.logging.provider", "jdk");
        Logger root = Logger.getLogger("");
        for (Handler h : root.getHandlers()) root.removeHandler(h);
        base = args.length > 0 ? args[0] : "http://127.0.0.1:47820";
        Client client = ClientBuilder.newClient();
        ResteasyWebTarget target = (ResteasyWebTarget) client.target(base);
        BlogPostApi posts = target.proxy(BlogPostApi.class);
        EchoApi echo = target.proxy(EchoApi.class);
        // An entity without @Consumes (json): RESTEasy's proxy builder refuses it unless given a default, which this
        // project's proxies take to be JSON.
        try {
            target.proxy(MoreApi.class);
            System.out.println("MoreApi without a default: built");
        } catch (RuntimeException e) {
            System.out.println("MoreApi without a default: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        MoreApi more = target.proxyBuilder(MoreApi.class).defaultConsumes(jakarta.ws.rs.core.MediaType.APPLICATION_JSON_TYPE).build();
        ClassApi types = target.proxy(ClassApi.class);
        try {
            target.proxy(CommaApi.class);
            System.out.println("CommaApi: built");
        } catch (RuntimeException e) {
            System.out.println("CommaApi: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        control("/__begin/resteasy");
        call("read", () -> posts.read("1"));
        call("read, a space and a slash", () -> posts.read("a b/c"));
        call("read, beyond ASCII", () -> posts.read("ä€"));
        call("read, sub-delimiters", () -> posts.read("a+b:c@d!$&'()*,;="));
        call("list", () -> posts.list(2, "scala"));
        call("list, None", () -> posts.list(1, null));
        call("update", () -> posts.update("3", new BlogPost("3", "Third", List.of("x", "ü"), 3)));
        call("delete", () -> { posts.delete("1"); return null; });
        call("raw", () -> posts.raw("9"));
        call("echo", () -> echo.echo("t9", List.of("a", "b c"), "body"));
        call("echo, query characters", () -> echo.echo("t", List.of("a+b&c=d", "é/?#", ""), "ü"));
        call("slow", () -> echo.slow(5));
        call("form", () -> echo.form("Ada L", List.of("x", "y"), "n=1"));
        call("form, None and nothing", () -> echo.form("a&b=c+d", List.of(), null));
        call("listed", () -> echo.listed("body"));
        call("two variables", () -> more.two("x y", 7));
        call("no media types", more::bare);
        call("an entity without @Consumes", () -> more.json(new BlogPost("4", "Fourth", List.of(), 0)));
        call("bytes", () -> more.bytes(new byte[] {0, 1, -1, 65}));
        call("repeated headers", () -> more.headers(List.of("1", "2"), null));
        call("cookies", () -> more.cookies("s1", "dark"));
        call("cookies, None", () -> more.cookies("s2", null));
        call("matrix", () -> more.matrix("red", List.of("s", "m l")));
        call("matrix after a variable", () -> more.matrixAfter("7", "blue"));
        call("patch", () -> more.patch("p"));
        call("head", more::head);
        call("options", more::options);
        call("media types of the trait", () -> types.post("c"));
        control("/__end");
        client.close();
        System.out.println("done");
    }
}
