package com.anjunar.scalaee.rs.rs0.exp6.resteasy;

import java.util.List;

/** Experiment 6's entity for RESTEasy: the same fields and values as exp6's Post, in the same order. */
public final class Post {
    public String id;
    public String title;
    public String slug;
    public String summary;
    public String body;
    public List<String> tags;
    public Author author;
    public boolean published;
    public long version;
    public String created;

    public Post() {}

    public static Post sample() {
        Post p = new Post();
        p.id = "3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f";
        p.title = "Experiment six: the floor under the REST layer";
        p.slug = "experiment-six-the-floor-under-the-rest-layer";
        p.summary = "A request of the application's kind through a servlet on the family's container, against RESTEasy on Undertow.";
        p.body = "The request has one path parameter, one global filter and an entity of about a kilobyte. It runs through the "
            + "servlet adapter on the container's engine, on the JVM and on Node.js, and through RESTEasy on Undertow's servlet "
            + "module on the JVM. A bare servlet on each container writes the same bytes, which tells the container's share "
            + "from the share of matching, binding and the pipeline. The same application answers the requests whose path a "
            + "container may change before the REST layer sees it: dot segments, an encoded slash and escapes in lower case.";
        p.tags = List.of("rest", "servlet", "floor", "benchmark");
        p.author = new Author("7c1e2d3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f", "RS0", "https://example.org/authors/rs0");
        p.published = true;
        p.version = 3L;
        p.created = "2026-12-07T10:00:00Z";
        return p;
    }

    public static final Post SAMPLE = sample();
}
