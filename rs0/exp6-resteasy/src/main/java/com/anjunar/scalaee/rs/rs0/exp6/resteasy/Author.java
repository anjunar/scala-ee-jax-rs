package com.anjunar.scalaee.rs.rs0.exp6.resteasy;

/** Experiment 6's entity for RESTEasy: public fields in the order of exp6's Scala class, written by Jackson. */
public final class Author {
    public String id;
    public String name;
    public String url;

    public Author() {}

    public Author(String id, String name, String url) {
        this.id = id;
        this.name = name;
        this.url = url;
    }
}
