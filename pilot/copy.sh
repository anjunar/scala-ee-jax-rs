#!/usr/bin/env sh
# Makes RS7's pilot copy (pilot/README.md): the application's blog REST module at anjunar-stack 52314401 into
# pilot/original/, and the eleven moved files with blog-rest.patch applied into pilot/blog-rest/. Git ignores both; the
# patch is the result. The application's checkout is only read.
#
#   sh pilot/copy.sh [path to anjunar-stack]     (from the repository's root; default ../anjunar/anjunar-stack)
set -eu
app=${1:-../anjunar/anjunar-stack}
commit=52314401a2ea79a6a6aeb91d60e7355f66e0036a
module=features/blog/rest/src/main/scala/com/anjunar/stack/blog/rest
moved=pilot/blog-rest/src/main/scala/com/anjunar/stack/blog/rest
rm -rf pilot/original pilot/blog-rest
mkdir -p pilot/original "$moved"
for f in $(git -C "$app" ls-tree --name-only "$commit" "$module/"); do
  git -C "$app" show "$commit:$f" > "pilot/original/$(basename "$f")"
done
# The moved files: every file the patch names, copied, then patched.
for n in $(sed -n 's|^+++ b/pilot/blog-rest/src/main/scala/com/anjunar/stack/blog/rest/||p' pilot/blog-rest.patch); do
  cp "pilot/original/$n" "$moved/$n"
done
patch -p1 --no-backup-if-mismatch --quiet < pilot/blog-rest.patch
echo "pilot/original: $(ls pilot/original | wc -l) files, $moved: $(ls "$moved" | wc -l) files"
