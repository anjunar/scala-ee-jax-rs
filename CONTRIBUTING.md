# Contributing to Scala EE JAX-RS

Questions, bug reports and pull requests are welcome, from people who use Scala EE JAX-RS as much as from people who
want to work on it.

## Questions, bugs and ideas

- A question, or an idea to talk over: [Discussions](https://github.com/anjunar/scala-ee-jax-rs/discussions).
- A bug, or a proposal that is concrete: [an issue](https://github.com/anjunar/scala-ee-jax-rs/issues/new/choose). The
  forms ask for what is needed to reproduce it.
- A vulnerability: never in public, but as [SECURITY.md](SECURITY.md) describes.

Write where the problem shows. If its cause is in another member of the family, the issue is moved there.

## Before a larger change

Open an issue or a discussion first, so that the work is not done twice or in a direction the project cannot take.
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) holds the design and the reasons for it, with numbered decisions. A
change that departs from a decision says so and changes the document too.

## Building and testing

[Building from source](README.md#building-from-source) in the README names the tools and the commands. `master` builds
on Scala EE JSON Mapper as 1.1.0-SNAPSHOT; until 1.1.0 is on Maven Central, publish it from its own `master` first
(`sbt publishAllLocal`).

There is no continuous integration in this repository yet. Run the README's checks that your change touches, and name
them in the pull request with the platform you ran them on.

## Pull requests

- Branch from `master`, which is the next minor release (1.1). The branch `1.0.x` takes only fixes for 1.0, and a fix
  goes to `master` first.
- A fix brings a test that fails without it. A new feature brings tests for every platform its module is built for.
- What 1.0 published stays binary and TASTy compatible: `sbt apiCheck` (MiMa and TASTy-MiMa) has to pass.
- Library code uses no run-time reflection and no class loading by name: what the code has to know about classes comes
  from Scala EE Reflection at build time.
- A change that a user notices gets an entry at the top of [CHANGELOG.md](CHANGELOG.md), under the version that is not
  released yet.
- Code, comments, commit messages and documents are in English. There is no formatter: keep to the style of the file
  you change.
- One pull request, one subject. Say what changes for a user and why, not only what the code does.

## Licence

Scala EE JAX-RS is under the [MIT licence](LICENSE). By contributing you agree that your contribution is under the
same licence.
