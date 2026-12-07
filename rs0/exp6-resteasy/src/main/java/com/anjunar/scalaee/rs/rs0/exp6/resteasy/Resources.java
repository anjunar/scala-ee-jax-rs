package com.anjunar.scalaee.rs.rs0.exp6.resteasy;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.ext.Provider;

/** Experiment 6's application for RESTEasy: exp6's App.scala, method for method. */
public final class Resources {
    private Resources() {}

    @Path("/posts")
    public static class Posts {
        @GET @Path("{id}") @Produces("application/json")
        public Post read(@PathParam("id") UUID id) { return Post.SAMPLE; }

        @GET @Path("{id}/raw") @Produces("application/json")
        public String raw(@PathParam("id") UUID id) { return Document.TEXT; }

        @POST @Consumes("application/json") @Produces("application/json")
        public Post create(Post post) {
            post.version = post.version + 1;
            return post;
        }

        @DELETE @Path("{id}")
        public void delete(@PathParam("id") UUID id) {}
    }

    @Path("/n")
    public static class Literal {
        @GET @Path("x") @Produces("text/plain")
        public String x() { return "literal x"; }
    }

    @Path("/p")
    public static class Variable {
        @GET @Path("{v}") @Produces("text/plain")
        public String v(@PathParam("v") String v) { return "v=[" + v + "]"; }
    }

    @Path("/")
    public static class Root {
        @GET @Produces("text/plain")
        public String root() { return "root"; }
    }

    @Path("/lang")
    public static class Lang {
        @GET @Produces("text/plain")
        public String lang(@HeaderParam("Accept-Language") String language, @QueryParam("q") String q) {
            return "language=" + (language == null ? "-" : language) + " q=" + (q == null ? "-" : q);
        }
    }

    @Path("/async")
    public static class Waits {
        @GET @Path("{ms}") @Produces("text/plain")
        public CompletionStage<String> waited(@PathParam("ms") int ms) {
            if (ms == 0) return CompletableFuture.completedFuture("waited 0");
            return CompletableFuture.supplyAsync(() -> "waited " + ms, CompletableFuture.delayedExecutor(ms, TimeUnit.MILLISECONDS));
        }
    }

    /** The one global filter of 15.2's request. */
    @Provider
    public static class NoSniff implements ContainerResponseFilter {
        @Override
        public void filter(ContainerRequestContext request, ContainerResponseContext response) {
            response.getHeaders().add("X-Content-Type-Options", "nosniff");
        }
    }

    public static class App extends Application {
        @Override
        public Set<Class<?>> getClasses() {
            return Set.of(Posts.class, Literal.class, Variable.class, Root.class, Lang.class, Waits.class, NoSniff.class);
        }
    }
}
