# Updating from upstream BlueMap

The fork follows upstream releases by **merging the release tag** into `bta`, never by rebasing (`bta` is published,
and merging keeps upstream's history and tags usable: `git log v5.31..bta` is everything the fork changed since).
Upstream builds on Java 25, the fork on Java 17, so every update also needs a short backport pass.

## Steps

1. **Merge** (fork root, clean `bta` checkout):
   ```
   scripts/merge-upstream.sh v5.32
   ```
   It fetches the tag and merges it without committing. Files the fork removed stay removed, including any new
   files upstream added in a removed folder (other platforms, Anvil chunk versions, SQL storage, ...;
   see [removed-features.md](removed-features.md)). Then it lists what's left for you:
   - **Upstream's new files**: keep the ones the fork uses (they still go through the Java 17 check below).
   - **Dependency changes**: a library that needs Java 21+ stays on its old version. Undo the upstream code that
     adapted to the new version too (in 5.31: BlueCommands 2.0.0, its port reverted with
     `git show 7ec576aa -- common/ | git apply -R --index`). Build-plugin bumps for removed platforms don't matter.
   - **API submodule**: in `bluemap-api`, merge the commit the script names into `bta`
     (`git fetch upstream && git merge --no-ff <commit>`), then in the fork `git -C api fetch && git -C api checkout <merge>`
     and `git add api`.
   - **Conflicts**: resolve by hand. Keep the fork's behaviour (marked `BlueMap for BTA` in comments; see
     [bta-behaviour-changes.md](bta-behaviour-changes.md)) and take upstream's fixes around it.

2. **Backport to Java 17**: `./gradlew spotlessApply compileJava compileTestJava` (the toolchain is 17, so Java 21+
   language features and APIs fail to compile). Usual fixes: `_` names become `ignore`/`unused`, pattern `switch`
   becomes an `instanceof` chain, virtual threads become the fork's bounded thread pool, `getFirst()`/`getLast()` on
   lists become `get(0)`/`get(size() - 1)`. Mark each with a `// BlueMap for BTA:` comment where it isn't obvious.

3. **Test**: `./gradlew spotlessCheck test :cli:release`, then build the mod (`bluemap-bta`: `./gradlew build`) and
   check it on a test server: maps load, tiles render and are served, live players/markers and SSE work.

4. **Commit** the merge as `Merge upstream BlueMap <version>`, listing the conflicts and backports in the message.

5. **Version mentions**: update the upstream version in `README.md`, `NOTICE.md`, `docs/bta-behaviour-changes.md`,
   `docs/removed-features.md` (the restore tag), and in `bluemap-bta`'s `README.md` and
   `docs/differences-from-bluemap.md`.

6. **Third-party notices**: `bluemap-bta`'s `THIRD_PARTY_NOTICES` lists every bundled component with its version.
   Compare it with what the update changed: BlueMap and BlueMapAPI versions, `gradle/libs.versions.toml`, and the
   web app's `common/webapp/package-lock.json` (three, vue, vue-i18n, hammerjs, hocon-parser). For a new component,
   add its licence text under `licenses/` too.

BlueNBT is updated when upstream BlueMap moves to a new BlueNBT version (`gradle/libs.versions.toml`): merge that tag
into `bluenbt`'s `bta` branch the same way.

## Past updates

- **5.29 → 5.31** (2026-12-09): web server hardening (request parsing, size limits, chunked bodies), TCP_NODELAY,
  routing rewrite, webapp tile loading, liquid face inset, dependency bumps. Conflicts: the web server's connection
  handling (fork keeps its bounded pool and SSE cap) and the SSE route. Backports: BlueCommands kept at 1.3.4,
  `ChunkedInputStream` pattern switch, `_` in `HttpConnection`.
