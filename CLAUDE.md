# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

It records **decisions and dead ends**, not an inventory of the code: if a fact is visible by reading the class, it
belongs in javadoc, not here. Each paragraph should answer "would a contributor do the wrong thing without this?"

## Working style

**A minimalism/YAGNI skill (e.g. `ponytail`) is welcome here and mostly agrees with this repo already.** Prefer the
laziest thing that works: reuse what is here, stdlib and platform before a dependency, deletion over addition, shortest
scoped diff, root cause over symptom. Much of what this file records *is* a YAGNI decision — the clearest one being the
`s3:` `LocationResolver` below: ~15 lines, technically easy, deliberately never written because the feature would be
half-supported. "Does this need to exist at all?" is the right first question, and here the answer was no.

Such a skill's rungs need a few repo-specific facts to come out right, because the lazy answer depends on what the code
has to support. These are *inputs* to the ladder, not exemptions from it:

- **The extension points are requested features, not speculative abstraction.** `OmeZarrOpener` exists so *third-party
  jars* can register an opener (issue #112); `PyramidBackend` so a backend can be switched at runtime. "No interface
  with one implementation" targets abstraction nobody asked for — these were asked for, so rung 1 is already answered.
  Same for `AbstractPyramidBackend`'s template method and `Pyramidal`.
- **Module and package boundaries are API, so merging them is a breaking change, not a shorter diff.** The five-module
  split is five published artifacts; opener and command discovery runs off the `@Plugin` annotation index; `PrefService`
  keys off a class's package *and name*. "Understand the problem before picking a rung" applies before consolidating any
  of it.
- **Design notes are explicitly requested output here, so they are not prose debt.** This file, commit bodies, and
  javadoc on non-obvious private helpers exist because the repo's history is how design decisions get reviewed. That
  is the "explanation the user explicitly asked for" carve-out, not an exception to it. Cutting duplicated
  restatements of code is always fine; cutting a reason, a rejected alternative, or a dead end is not.

One genuine override: **do not add tests unprompted — offer them instead.** This repo does not want the "leave one
runnable check behind" reflex; the existing suites are where tests go when asked for.

## What this project is

A Fiji/ImageJ plugin that provides drag-and-drop support for opening OME-Zarr (Open Microscopy Environment – Zarr) image
datasets. It supports OME-Zarr v0.4 (Zarr v2), v0.5 and v0.6 (Zarr v3) and integrates with both ImageJ and BigDataViewer for
multi-resolution visualization.

## Build and test commands

**Java baseline: 8.** The `pom-scijava` 45 parent defaults `maven.compiler.release` to 11, but the root `pom.xml`
overrides it back to 8 (`scijava.jvm.version=8`, `scijava.jvm.build.version=[1.8.0-101,)`) so the plugin keeps running
on **both Fiji-Stable (Java 8) and Fiji-Latest (Java 21)**. Targeting release 8 requires that every dependency also be
release-8 bytecode — the `EnforceBytecodeVersion` enforcer rule fails the build otherwise. pom-scijava 45 resolves some
BigDataViewer artifacts at release 11, so the root pom pins Java-8-compatible versions:
`bigdataviewer-core.version=10.6.8` and `bigdataviewer-vistools.version=1.0.0-beta-36`. If you bump either (or the
pom-scijava parent) and the enforcer reports a "Banned Dependency … bytecode version" for a new transitive artifact,
either pin an older release-8 build of it or drop the Java-8 override and accept Java-11-only (Fiji-Latest) support.

This is a multi-module Maven reactor; commands run at the repo root operate on all modules.

Be careful with running the full test suite: it takes about 2 minutes on a 2025 MacBook Pro. Thus try to run single
tests or test classes first and the full suite only when really necessary.

```bash
mvn clean package                                     # build all modules
mvn test                                              # run all tests across all modules (4 GB heap – configured in pom.xml)
mvn -pl ome-zarr-fiji test -Dtest=ClassName           # single test class (scope to its module)
mvn -pl ome-zarr-fiji test -Dtest=ClassName#methodName  # single test method
mvn -pl ome-zarr-n5 -am test                          # build & test one module plus its upstream modules
mvn clean verify -Pcoverage                           # aggregated JaCoCo coverage → ome-zarr-coverage-report/target/site/jacoco-aggregate/jacoco.xml
```

Single-class/method runs are scoped to the owning module with `-pl` (a bare `-Dtest=` at the reactor root fails in
modules that lack the class). `-am` ("also make") builds the upstream modules a `-pl` target depends on without a prior
`mvn install`.

Blosc native library is required for tests. On macOS:

```bash
brew install c-blosc
export DYLD_LIBRARY_PATH=$(brew --prefix c-blosc)/lib:$DYLD_LIBRARY_PATH
# both flags are needed: n5-blosc loads libblosc via JNA (jna.library.path), and
# macOS SIP strips DYLD_LIBRARY_PATH from the forked test JVM
export JAVA_TOOL_OPTIONS="-Djava.library.path=$(brew --prefix c-blosc)/lib -Djna.library.path=$(brew --prefix c-blosc)/lib"
```

## Architecture

**Two independent entry paths**, both ending in `OmeZarrOpenActions.openWithSettings()`:

- **Via SciJava `IOService`** (drag-and-drop, `fiji://` links): `OmeZarrIOPlugin` – an `IOPlugin` that claims any
  `Location` whose URI passes `ZarrUtils.isZarr(URI)`. It accepts both `FileLocation` (drag-and-drop) and remote
  locations (`HTTPLocation`/`URLLocation`); `Location`s with no URI (`Location.getURI()` returns `null`, e.g.
  `BytesLocation`) are declined.
- **Directly, bypassing `IOService`** (clipboard paste – menu command, toolbar button, Ctrl/Cmd+Shift+V):
  `PasteToOpenAction.pasteFromClipboard()` calls `openWithSettings()` itself, as does `OpenOmeZarrCommand`
  (`File > Import > OME-Zarr...`, a folder chooser — issue #40) and `OpenOmeZarrArchiveCommand`
  (`File > Import > OME-Zarr Archive (.ozx)...`, a file chooser), which share `FileImportHelper`. **Do not merge them
  into one input**: a Swing file chooser is directories-only or files-only, never both (`FILE_AND_DIRECTORY_STYLE`
  reaches `SwingFileWidget`'s drop filter but not its Browse button), and a custom `InputWidget` did not fix it.
  Paste deliberately does not route through `OmeZarrIOPlugin`: it adds clipboard reading, user-facing error messages via
  its `errorHandler`, and the `s3:` bypass below — none of which fit the `IOPlugin` contract. Nothing in this repo calls
  `IOService` itself.

One entry point deliberately does **not** end in `openWithSettings()`: `OpenOmeZarrAsDatasetCommand`
(`Plugins > OME-Zarr > Open OME-Zarr as Dataset`, issue #40) takes the location as a single `String` input and declares
a `PyramidalDataset` output, so scripts can capture the image. It cannot honor the chosen `OmeZarrOpener` — BDV and the
selection dialog produce no `Dataset` — so it always reads one, via `OmeZarr.readPyramidalDataset()` with the
persisted backend, at full resolution (it resets the preferred width that `createOmeZarr` sets). Neither that method nor the command displays the
image: the
`@Parameter( type = ItemIO.OUTPUT )` on the `dataset` field only hands it to the caller, and a script that captures it
decides what to do with it. Being plain text rather than a chooser, it accepts `http(s):` too, but *not* `s3:`.

A second one is dropping onto the image area of a BDV window this plugin opened: `OmeZarrBdvDropListener.install`
(called for a new window by the two BDV openers and by `OpenInBDVCommand`) puts an AWT `DropTarget` on the
viewer's image area, whose `OmeZarrBdvDropListener` adds the dropped OME-Zarr to *that* window via
`OmeZarr.showInBdv( BdvHandle )`, ignoring the configured opener — where it was dropped already says what the user wants. It validates with `isZarr` like every other route (so no `s3:`) and
reads with the persisted backend and preferred width, loaded at drop time. It lives in `fiji-ui` because those settings
do, so a script calling `OmeZarr.showInBdv()` directly gets a window without it. BDV windows opened by other tools get
no drop target: see issue #127 and bigdataviewer/bigdataviewer-core#227.

`OmeZarr.showInImageJ()`/`showInBdv()` return what they showed (`null` on failure or when the user
declined) and `OmeZarrOpenActions` mirrors that; the plugin's own call sites want only the side effect, hence the
`@SuppressWarnings( "UnusedReturnValue" )` — the values exist for API and script users.

### `s3:` support is paste-only, deliberately

`ZarrUtils.isZarr` probes the local filesystem (`.zarray` / `zarr.json`) and HEAD-requests known metadata files over
HTTP, but **cannot probe `s3:`** (`ome-zarr-imglib2` has no AWS dependency at all, and an `s3://bucket/key` URI names
neither region nor endpoint; see its javadoc). So `PasteToOpenAction` skips the check for that scheme and opens
directly, passing a plain `java.net.URI` to `openWithSettings` — that path never touches SciJava's `Location` layer, and
the backend builds its own `S3Client`. Every other entry route validates with `isZarr` and therefore refuses `s3:`.

`fiji://…?p=s3://…` fails one layer above us, in the string→`Location` conversion that `OpenLinkHandler` does before it
can call `IOService.open(Location)`:

- `open/url` validates with `new URL(p)`, and `java.net.URL` (unlike `URI`) only accepts protocols it has a stream
  handler for → `MalformedURLException: unknown protocol: s3`, caught and logged inside fiji-links. We are never
  consulted. **Not fixable from here.**
- `open/source` calls `LocationService.resolve(p)`. Resolution is one `LocationResolver` plugin per scheme
  (`FileLocationResolver` for `file` in scijava-common, `HTTPLocationResolver` for `http(s)` in scijava-io-http) and
  none claims `s3`, so `resolve(URI)` returns `null` and `resolve(String)` falls back to treating the whole string as a
  *relative filename* → a bogus `file:/<cwd>/s3:/bucket/…`. `OmeZarrIOPlugin` is handed that, i.e. by then there is no
  `s3:` URI left to accept — which is why relaxing `isZarr` for `s3` would not help links at all.

The second one *is* fixable from here: we only ever use `Location.getURI()`, never a `DataHandle`, so a ~15-line
`LocationResolver` for `s3` returning `URILocation` would do it — both classes live in scijava-common, so no
scijava-desktop and no Java-8 breakage. **We still won't**: it would fix `open/source` while `open/url` keeps failing,
and half-working link support is worse for users than a clear "not supported". Revisit when fiji-links itself handles
non-`java.net` schemes (e.g. falling back to `LocationService.resolve` when `new URL(p)` throws); links then get `s3:`
for free, with no change here.

**Named AWS profiles** (issue #82) are how private buckets and non-AWS endpoints are reached: credentials stay in
`~/.aws/*` (no key fields in any dialog, nothing secret in `PrefService`), and the user only picks a profile *name* in
`S3Settings` — a dialog of its own, since most users never need it and it means nothing on Fiji-Stable, but stored in
`OmeZarrOpeningSettings` next to the backend, so each open reads one settings object. The name travels as a
constructor argument of the backend (`OmeZarrBackend.create( awsProfile )`), so callers only need
`PyramidBackend`. A setter on `AbstractPyramidBackend` forced callers onto the abstract class, and a setter on the
interface would have to throw for every backend that cannot read `s3:` (PR #139 review). Both backends build a fresh
`S3Client` per open, so a changed profile applies to the next open without a restart.
`AwsProfiles` (in `ome-zarr-imglib2`) parses the two files itself rather than using the SDK's `ProfileFile`: the dialog
lists the profiles, and it must not link AWS classes on Fiji-Stable. Do not "simplify" it back to the SDK parser; keep
it agreeing with it instead (the SDK skips profile names outside `[A-Za-z0-9-/.%@_:+]` and merges `region` from both
files). A chosen profile that has since vanished from the files makes `AbstractPyramidBackend.read` throw
`AwsProfileNotFoundException`, which `OmeZarr` reports — left to the SDK, it would silently fall back to anonymous
access on AWS. The remaining SDK wiring (`defaultProfileName` for region and `endpoint_url`, a profile-named credentials
chain with anonymous fallback) is duplicated in `S3StoreFactory` and `N5PyramidBackend.configureS3`, because no module
both backends share may depend on the AWS SDK.

**Private buckets addressed by `https:` URL** get the same profile, on every entry route and in both backends. What
marks such a URL is one SDK-free probe, `S3Endpoints.isPrivateBucket` in `ome-zarr-imglib2` (n5-factory's
`isS3EndpointHttp`, restricted to a 403): an anonymous request answered with 403 plus an `x-amz-*` header. Its
check of the `AccessDenied` body was dropped, since every endpoint seen sends the header.
**Only such a URL is read through S3 with the profile.** Every other `https:` URL, public S3
included, stays anonymous, because a profile's keys sent to a public bucket on another endpoint make it refuse the
request. Hence N5 gets `configureS3` for `https:` only with a named profile and only after the probe, while without a
profile it keeps n5-universe's own S3 detection. zarr-java reads `http(s):` anonymously first and probes only after a
failed open, so public datasets pay no extra request. A private bucket is read with `S3StoreFactory.create` (endpoint =
the URL's host, bucket = first path segment, path-style), or with `HttpStore` when the AWS SDK is missing.
`ZarrUtils.checkZarr` cannot look into such a bucket, so after an all-403 search it lets the URL pass, as paste does for
`s3:`, and the backend reports what remains. When all `HEAD`s were refused with `x-amz-*` headers it needs no
probe. The `AwsProfileNotFoundException` check covers these URLs too. A missing profile is checked before the probe, so
it costs nothing when the profile exists.

**`S3Endpoints` remembers every answer for the session**, so `checkZarr`, both backends and the profile check share it:
a known private bucket costs no `HEAD` and no probe on later opens, and goes to S3 straight away. It is keyed **per
location, not per bucket**, and holds for everything below it. A public bucket that forbids listing answers 403 for a
missing key, so one mistyped URL must not mark the whole bucket private. A probe without an answer (timeout, network
error) is not remembered.

An installation without the AWS SDK on the classpath (Fiji-Stable) only notices when the first `s3:` URI is opened —
see `S3StoreFactory` under `ome-zarr-zarrjava` for the lazy-loading rule and the `S3SupportUnavailableException` it
throws so the user gets a "get Fiji-Latest" message instead of a linkage stack trace.

**`fiji://` links need no code of ours.** Fiji-Latest ships `sc.fiji:fiji-links` (verified present in a Fiji-Latest
`jars/` alongside `scijava-desktop` and `scijava-io-http`). Its `OpenLinkHandler` owns the
`fiji://open/{file,url,source}?p=…` syntax, the OS-level scheme registration, and the URI parsing, and finishes by
calling `IOService.open(Location)` – which dispatches to whichever `IOPlugin` claims the location, i.e. to
`OmeZarrIOPlugin`. So `fiji://` links honor the user's chosen `OmeZarrOpener` for free. **Do not add a `LinkHandler`
plugin
of our own**: it would need `org.scijava:scijava-desktop` (Java 11 bytecode, breaking the Java-8/Fiji-Stable baseline,
and its unresolvable plugin *type* string in the annotation index makes `DefaultPluginService` log `"1 exceptions
occurred during plugin discovery."` on every Fiji-Stable start), and it would compete with `fiji-links` for the same
URIs — `HandlerService.getHandler` returns the first match by priority, so which one wins would be arbitrary. See the
abandoned `add-link-handler` branch and issue #68 / PR #101 for that dead end.

### Core data model

`PyramidBackend` has one real method (`<T> PyramidContents<T> read(URI)`) plus a `getName()` default that backends
override with their library's display name (`"N5"`, `"zarr-java"`) for user-facing messages. `AbstractPyramidBackend`
implements `read` as a template method – try the multiscales group, fall back to a single array (parent multiscales
group first, then the array's own `dimension_names`) – and leaves `protected abstract` hooks for the
reader-specific steps: `readMultiscale`, `tryReadLevelFromParent` and `tryReadArrayNodeOnly` (the two `try*` hooks
return `null` for "not applicable, try the next"; the last one throws `NotAMultiscaleImageException` when there is no
array at all, so a missing location is never reported as unknown axes). `read` and `readSingleArray` are `final`, so
the order is fixed for every backend. `PyramidContents` is immutable except for pixel data (issue #114): accessors hand
out copies or unmodifiable views, but the lazily loaded `CachedCellImg`s are shared, since copying one would read the
whole dataset — this matters because `OmeZarr` caches one instance for every opener, third-party ones included. Each
backend also exposes a static `readPyramid(URI)` convenience entry point for outside API users — not named `read`,
because Java forbids a static method hiding an inherited instance method.

**Label images (issue #205)** are discovered in `read`, not by a public backend method: `readMultiscale` adds the names
to its result (`PyramidContents.labelImageNames()`) through the template's `addLabelImageNames`, the way `omero`
travels with it. It does so while it still has the group open. A separate `readLabelImageNames` hook opened the image a
second time and was removed for that. It costs one metadata request per open (a 404
when there is no `labels/` group), and a failure is logged rather than thrown, since labels must not keep the image
from opening. Only names are read, not the label images themselves: each one is a full multiscale image of its own,
read with `read( uri/labels/<name> )` when a caller wants it. The lookup is skipped for a label image (one with
`labelMetadata()`, the spec's `image-label`, so no probe for `labels/0/labels`) and for `.ozx` archives, whose label
images cannot be addressed yet. The two accessors are deliberately not named after the spec keys (`labels`,
`image-label`), because those two names were too easy to mix up. zarr-java exposes `image-label` only for OME-Zarr
0.5 and later, so with that backend 0.4 label images have no `labelMetadata()`.

`OmeZarr.showInBdv` adds the listed label images to the image's window, inactive, named as in the `labels` list
(`PyramidContents.withName`). Their colors come from the metadata only, via `LabelConverter`: a uniform or odd palette
is shown as written (this repo does not curate metadata), and only label values without any color get one from
`GlasbeyOnDarkLut`. That palette is copied from Fiji's `luts/glasbey_on_dark.lut`, because neither Fiji nor SciJava
offers it as an API (TrackMate and Mastodon copy theirs too), and `LUTService` only finds the file inside a Fiji
installation. A golden-ratio hue sequence was tried first and dropped: its colors were technically distinct but often
looked the same. BDV's color control is therefore disabled, and its display range filters label values instead. The label images
load through the image's queue via `PyramidalBdv.onSameQueue`, so the queue itself is never handed out: since #113
`PyramidalBdv` exposes only its `CacheControl` side, because a caller holding the `SharedQueue` could shut down or
flood a queue the pyramidal owns.

`LabkitOpener` adds them to Labkit's BigDataViewer through the same `OmeZarr.addLabelImagesToBdv`. `BdvUtils.show`
therefore sets the `BdvHandle` client property only on a window it opens: when adding to Labkit's viewer it would
otherwise make "add to active window" target Labkit, and only for images that have label images. "Add to active"
is for standalone BDV windows, not for a BDV that is part of another tool. In ImageJ (`showInImageJ`, both variants)
each label image opens as a window of its own, decided on PR #206 over a mask overlay or an extra channel. The label
windows open first, so the image window ends up in front and stays the active pyramidal. The label level is the one
matching the opened image level by width, not by index, since a label pyramid may have fewer levels or start coarser.
ImageJ shows them as plain grey values, without the metadata colors. `readLabelImages` logs and skips label images
that cannot be read, but does not catch failures while showing one: that is a bug and should surface.

**A too-old reader library is reported, not thrown at the console.** A Fiji-Stable installation whose N5 stack predates
this plugin fails inside the backend with a `NoClassDefFoundError` (e.g. on `OmeNgffMetadataParser`), which is useless
to a user. `read` therefore catches it and rethrows `ReaderLibraryUnavailableException` (extends `StoreAccessException`,
exposes the missing class through `getMissingClass()`); `OmeZarr.showReaderLibraryUnavailableError` names the backend and
the missing class and points at Fiji-Latest. The multiscale/single-array fallback lives in a private
`readMultiscaleOrSingleArray` for exactly this reason: a `NoClassDefFoundError` from `readSingleArray` inside the
`catch ( NotAMultiscaleImageException )` block would not be caught by that same `try`. The guard only spans `read` —
cell images are lazy, so a class missing solely on the chunk-read path still surfaces later, on a viewer thread. The
`s3:`-specific `S3SupportUnavailableException` is thrown deeper and converted before it ever reaches this guard.

`PyramidContents.suggestResolutionLevel(Integer preferredMaxWidth)` returns the `NO_MATCHING_LEVEL` sentinel rather
than silently falling back when no level is narrow enough; the caller decides (`OmeZarr` offers
`smallestResolutionLevel()` and asks).

The `tryReadArrayNodeOnly` route can only invent a calibration – `AxisCalibration.createPlaceholderCalibration` builds
axes with scale `1.0` and an empty unit, because a bare array names its axes (Zarr v3 `dimension_names`) but not their
scale. Such contents are built through `PyramidContents.singleLevelWithPlaceholderCalibration(...)`, the only way to set
the `hasPlaceholderCalibration` flag, so the guess always travels with the image; `AbstractPyramidBackend` also logs a
warning. Every `OmeZarr` display path refuses to show a flagged image unless the user confirms. An array whose axes
cannot be named at all (Zarr v2 without a readable parent) remains a hard `SingleArrayAxesUnknownException`.

`OmeZarr` picks a backend (`OmeZarrBackend`: N5 or ZARR_JAVA), reads and caches the `PyramidContents`, and wraps it into
either a `PyramidalDataset` (extends `DefaultDataset`, for ImageJ) or a `PyramidalBdv` (per-channel BDV
`SourceAndConverter` lists, volatile-wrapped per resolution level) – both implement the marker interface `Pyramidal`.

### Opening modes are an extension point, not an enum

(issue #112) `OmeZarrOpener` (in `ome.zarr.fiji.open`, module `ome-zarr-fiji`) is a plain `SciJavaPlugin`: any Fiji
plugin
registers itself as an opening option with nothing but `@Plugin( type = OmeZarrOpener.class, name = …, label = …,
iconPath = … )` on a class in its own jar. **Deliberately no custom annotation**: `@Plugin` already carries
name/label/description/iconPath/priority, scijava-common's annotation processor indexes it for free in every downstream
jar, and `PluginInfo.getIconURL()` resolves the icon out of the *contributing* jar, which is what makes third-party
dialog icons work at all. A static mutable registry was the other candidate and loses: filling it needs startup code,
i.e. a SciJava plugin anyway.

- `OmeZarrOpener.open( OmeZarr )` – called off the EDT; `tooltip( omeZarr )` is an optional dynamic tooltip (only
  `ScriptEditorOpener` uses it, to name the configured script). Deliberately **no `supports( omeZarr )` pre-filter**: no
  shipped opener needs one, and only the selection dialog could honor it — the direct dispatch in `openWithSettings`
  runs whichever opener the user configured regardless — so a half-honored hook is worse than none. Adding a
  `default` method later is source- and binary-compatible, so it can arrive when a downstream opener needs it.
- **The parameter is the `OmeZarr` itself, not a request object.** A `ZarrOpenRequest` carrying `uri`/`context`/
  `backend`/`preferredMaxWidth`/`errorHandler` plus a lazily built `reader()` existed until 0.9 and was deleted: every
  field duplicated one `OmeZarr` already had, and the laziness bought nothing because the `OmeZarr` constructor is
  pure field assignment — `readContents()` is what reads. Do **not** reintroduce a bare `open( URI )`: an `OmeZarr` carries
  *the user's configured backend and preferred width*, which a URI does not, and sharing one instance is what lets the
  selection dialog and the opener it picks share the cached `PyramidContents`. Third-party openers that read for
  themselves use `uri()` alone; `context()` and `errorHandler()` exist on it so they need nothing else.
- **The type is `OmeZarr`, not `OmeZarrReader` (0.9).** `opener.open( omeZarr )` reads as prose where
  `open( reader )` put a tool-noun in the object slot, but the deciding reason was a collision: once `OmeZarrOpener`
  existed, ten locals of the reader type were named `opener`, and `OmeZarrOpenActions.defaultOpener()` returned a
  *reader* while `OpeningBehaviorSettings.defaultOpener` held the actual default opener **name**. Since issue #162 the
  only factory is `OmeZarrOpeningSettings.createOmeZarr`, and `OmeZarrOpenActions` has no `showInImageJ`/`showInBdv`
  delegates and no URI constructors: a `withX` factory there returning an `OmeZarr`, next to `openWithSettings`, read
  as a builder of the actions class, and a delegate that silently differed from `OmeZarr.showInBdv` (it installed the
  drop target) hid that difference. Callers use `OmeZarr` directly. The class stays in `ome.zarr.fiji.read`: it does read, and moving it would leave that package
  holding nothing but `exceptions`.
- `OmeZarrOpenerService` – `AbstractPTService<OmeZarrOpener>`: lists openers by priority, runs one by name, and resolves
  what
  a persisted setting means (`effectiveOpenerName`).
- Shipped openers – `imagej-preferred-resolution`, `imagej-highest-resolution`, `bdv-multi-resolution`,
  `bdv-add-to-active`, `labkit`, `n5-importer-dialog`, `n5-viewer-dialog`, `script-editor` – are one class each, next to the
  `OmeZarrOpenActions` they drive. Only the extension point itself sits in `ome-zarr-fiji`: that is the artifact a downstream opener compiles
  against, and it stays free of concrete openers. Help is a plain button, not an opener.
- `LabkitOpener` (issue #172) lives here, with `labkit-ui` `provided` since Fiji ships it. Putting it into Labkit was
  tried and dropped: every Fiji without our update site would then log a plugin-discovery exception for its
  unloadable `@Plugin` type.

The selection dialog (`OmeZarrOpenActionChooser`, one icon button per offered opener) is **not** an opener: it opens
nothing, it *picks* one. The persisted setting is therefore a `String` that is either an opener `name` or the sentinel
`OmeZarrOpenerService.ASK`. Making the dialog an opener too, for one uniform list, would need a recursion guard – more
machinery for no user-visible gain.

**Who becomes the default** (issues #112, #191): an explicit user choice always wins. When *nothing* is persisted, the
default is the selection dialog (`ASK`), unless the highest-`priority` opener sits above `Priority.HIGH`. Installing a
plugin must never silently override a decision the user already made. The shipped openers sit at `Priority.HIGH` and
below, so a third party declares `Priority.VERY_HIGH` to be the out-of-the-box default. A persisted name whose opener
is gone (plugin uninstalled) logs and falls back to that same default.

**Settings** are persisted across Fiji sessions via SciJava `PrefService`, read/written through `OmeZarrOpeningSettings`
(opener name, preferred width, reader backend – the backend defaults to `OmeZarrBackend.ZARR_JAVA`) and surfaced via the
`OpeningBehaviorSettings` command, whose choices are built from the registered openers rather than from a fixed list.
The pref key stays `"ZarrOpenBehavior"`, but the four names the removed `ZarrOpenBehavior` enum wrote are **not**
migrated: a migration map existed and was deliberately deleted, because adoption at 0.7 is small enough that carrying
it is not worth the code. A 0.7-and-earlier preference therefore reads as an unknown opener name and lands in the
"configured opener is not installed" fallback in `OmeZarrOpenActions.openWithSettings` – the default above, one
`info` log, nothing thrown – and the next visit to `OpeningBehaviorSettings` overwrites it. `getOpenerName()` returns
`null` for "never configured", which is what lets the priority rule above apply.

**zarr-java is the default backend but optional at runtime** (issue #187): a Fiji without the OME-Zarr update site
may lack `ome-zarr-zarrjava` or `zarr-java`. `OmeZarrOpeningSettings.getBackend()` already returns N5 then, so no
caller has to remember a separate "effective backend" call (a public `effective()` existed during review and was
dropped for that reason). Saving still writes the configured `ZARR_JAVA`, so enabling the update site restores it.
`OmeZarrBackend.create` falls back as well, for callers that use the enum directly. The user is told by a modal
dialog, once per session, from `openWithSettings` and not from `createOmeZarr`: that factory also serves
`OpenOmeZarrAsDatasetCommand`, which must stay dialog-free so that unattended macros do not hang. The probe sits in a holder class so it runs and logs once,
on first use. `OmeZarrBackend` still imports `ZarrJavaPyramidBackend` directly: verified to load without it, since the
`new` is only resolved when that branch runs. `ome-zarr-zarrjava` stays a `compile` dependency of `fiji-ui`, since Fiji
installs jars from update sites, not through Maven scopes. `ZarrJavaMissingTest` runs in a surefire execution of its
own that drops the `zarr-java` jar from the test classpath, and the default execution skips it.

**Active-window tracking:** `ActiveViewerService` is the only AWT focus listener: it tracks the most recently focused
image viewer, an ImageJ `ImageWindow` or a BDV `ViewerPanel`, whoever opened it. `PyramidalService` follows it to track
the active `Pyramidal`, which `PyramidalPreprocessor` auto-fills into any `Pyramidal`-typed command parameter.
"BigDataViewer (add to active window)" asks it for the active viewer and `BdvUtils.bdvHandleOf` for its handle. **Keep
it one listener**: "an ImageJ window takes over, the toolbar and dialogs don't" is a precedence rule both consumers need,
and two trackers drifting apart is what caused the "sticky BDV" bug (`ed658c70`). It listens to `"focusOwner"`, not
`"activeWindow"`, so that two viewers in one window (BigWarp) stay apart. Focus in a BDV side panel lies outside the
`ViewerPanel`, hence the "only viewer in the window" fallback. Focus events arrive after `show()` returns, so
`OmeZarr.showInBdv` and `OmeZarr.showAsDataset` report the new viewer themselves. `bdvHandleOf` reads a client property
`BdvUtils.show` puts on the panel, mirroring the `BdvHandle.of( ViewerPanel )` proposed upstream in
bigdataviewer/bigdataviewer-core#227 — once that exists, delegate to it and BDVs opened by other tools work too.

Note: `BdvHandleService` is test/example-only now (`ome-zarr-fiji-ui/src/test/java/ome/zarr/examples/demo/`), not part
of the shipped plugin.

## Modules

Multi-module reactor. The root `pom.xml` is the aggregator (`ome.zarr:ome-zarr-java`, packaging `pom`) and inherits
`pom-scijava`. Each module lives in its own directory `ome-zarr-<name>/` with its own `pom.xml` and carries its own
SciJava provenance (required by the enforcer). Five published modules:

**groupId is `ome.zarr`, matching the Java packages, and deployment goes to maven.scijava.org** – the two decisions are
one. The SciJava Nexus hosts any groupId, so `ome.zarr` needs no verification there; that is where 0.6.x and earlier
live (`https://maven.scijava.org/repository/releases/ome/zarr/…`) and where releases go again. What routes a release is
the root pom's `<releaseProfiles>sign,deploy-to-scijava</releaseProfiles>`: SciJava's `ci-build.sh` reads that property
and picks the target from it (`*deploy-to-scijava*` needs the `MAVEN_*` secrets, `*sonatype-oss-release*` the
`CENTRAL_*` ones – `.github/workflows/build.yml` passes both sets, so the unused ones are inert).

**Maven Central is not an option under this groupId** and that is the whole reason the project briefly published as
`sc.fiji:ome-zarr-fiji:0.3.x`: Central only accepts a deployment whose groupId sits in a namespace verified for the
publishing account. `sc.fiji` is verified for the SciJava account whose token the CI uses; `ome.zarr` is verified for
nobody and cannot be, since its reversed domain `zarr.ome` has no TLD to prove ownership of – a 0.7.x attempt failed
with `Namespace 'ome.zarr' is not allowed`. So going back to Central means switching every `<groupId>` again *and*
`releaseProfiles`; an org-owned namespace (`io.github.bioimagetools`, or `org.bioimagetools` if the domain is ever
registered) would be the alternative. Java package names stay `ome.zarr.*` through all of this.

- **`ome-zarr-imglib2`** – package `ome.zarr.imglib2` (+`.metadata`, `.exceptions`, `.s3`, `.util`); backend-agnostic
  core. No Fiji or backend dependency.
- **`ome-zarr-n5`** – `ome.zarr.n5` (`N5PyramidBackend`, N5-universe, OME-NGFF v0.3–v0.5); depends on imglib2 +
  external N5-universe (codecs `n5-zarr`/`n5-blosc`/zstd arrive transitively via `n5-universe`).
- **`ome-zarr-zarrjava`** – `ome.zarr.zarrjava` (`ZarrJavaPyramidBackend`, Zarr v2/v3); depends on imglib2 +
  `dev.zarr:zarr-java`. It is the only backend that reads **zipped OME-Zarr archives (`.ozx`)**. An archive *is* the
  multiscale image: only a URI whose last segment ends in `.ozx` is one (`ZarrUtils.isOzxArchive`), so `…/img.ozx/0` is
  not addressable and fails like any other bad path. `resolveHandle` wraps it in a `ReadOnlyZipStore`, addressing the
  archive as a named entry of its parent store, not a store root — `HttpStore` appends a slash to a root and
  `GET /img.ozx/` is a 404. `ZarrUtils.isZarr` judges an archive by the file alone, since looking inside means reading
  the whole ZIP index. Other backends refuse archives up front: `N5PyramidBackend.openReader` throws
  `ZipArchiveUnsupportedException`, which `OmeZarr` turns into "switch the reader backend to zarr-java".

  OME-Zarr v0.6 also moves rotations/affines into the multiscales-level `coordinateTransformations` (intrinsic →
  e.g. "world"), which zarr-java's version-independent `getMultiscaleNode` leaves out. `MultiscaleTransformV06` reads
  them from the typed v0.6 entry and `ZarrJavaPyramidBackend` pre-concatenates them onto every level transform. Only
  linear types with inline parameters map onto an `AffineTransform3D`; displacements, coordinates, `mapAxis` etc. are
  skipped with a warning so the image still opens in its intrinsic space. v0.6 scenes are not read yet.

  Every AWS SDK reference lives in the package-private `S3StoreFactory` (the AWS SDK arrives transitively via
  zarr-java), so the SDK is loaded only when S3 is actually read: an `s3:` URI, or an `http(s):` URL whose anonymous
  request an S3 endpoint refuses with 403 (a private bucket addressed by URL, like N5 reads it). Public `http(s):`
  datasets and `file:` never touch it, and without the SDK such a URL stays plain HTTP. Keep `ZarrJavaPyramidBackend` AWS-free — `catch` clauses included: a handler's exception type is resolved when
  the class is *verified*, not when the handler runs, so `catch ( SdkException e )` there would load AWS classes on
  every open. Hence `openMultiscaleImage` catches `RuntimeException` and delegates the `instanceof SdkException` test
  to `S3StoreFactory.isSdkException`, guarded by a `ZarrUtils.isS3( uri ) &&` short-circuit that keeps every other scheme from
  resolving that call. The flip side of lazy loading is that an installation without the AWS SDK (Fiji-Stable) only
  notices on the first `s3:` open: linking `S3StoreFactory` then throws `NoClassDefFoundError`. `createS3Store` catches
  that and throws `S3SupportUnavailableException` (in `ome-zarr-imglib2`, extends `StoreAccessException`), which
  `OmeZarr` turns into a "get Fiji-Latest" message plus a one-line warning instead of a linkage stack trace. That
  exception must be re-thrown ahead of the `catch ( RuntimeException e )` above, or its `isSdkException` call would fail
  to link too — on exactly the installation the message is about.
- **`ome-zarr-fiji`** (+`.bdv`, `.ij`, `.read`, `.read.exceptions`, `.open`, `.plugins`, `.util`) – ImageJ/BDV integration and, in
  `.open`, the `OmeZarrOpener` extension point alone – a downstream opener depends on this module, not on `-ui`. It
  ships
  no opener of its own, so `OmeZarrOpenerService` names no default opener either: with an empty registry
  `effectiveOpenerName` returns `null` and `OmeZarrOpenActions` falls back to `ImageJPreferredResolutionOpener`. Depends
  on
  imglib2 only (no backend artifact, and no N5 library at all outside test scope – the former `N5Utils.open()`
  single-scale fallback in `OmeZarr` is gone, single arrays are read through the selected backend as one-level
  pyramids).
- **`ome-zarr-fiji-ui`** – `ome.zarr.fijiui` (+`.open`, `.open.openers`, `.open.options`, `.plugin`,
  `.plugin.command.*`, `.dialog`, `.util`); the OME-Zarr `IOPlugin` (drag-and-drop and `fiji://` links) in `.plugin`,
  Swing dialogs in `.dialog`, the eight built-in `OmeZarrOpener`s in `.open.openers`. The SciJava commands sit in three
  sibling packages under `.plugin.command`, one per menu location: `.fileimport` for the two `File > Import` entries
  plus their shared `FileImportHelper` (package-private, so its tests live there too), `.tools` for the
  `Plugins > OME-Zarr` entries, and `.settings` for `OpeningBehaviorSettings`, `S3Settings` and `UserScriptSettings`.
  Commands are discovered through the `@Plugin` annotation index, not by package, so moving one between these
  packages does not touch its menu path – but `PrefService` keys off **both** the package and the simple class name
  (`DefaultPrefService.prefs(Class)` is `userNodeForPackage( c ).node( c.getSimpleName() )`), so *moving or renaming* a
  class used as a preference key (as `ScriptUtils` uses `UserScriptSettings`) resets that stored setting. Renaming
  `ZarrOpeningSettings` to `OmeZarrOpeningSettings` in 0.9 did exactly that, deliberately: opener, preferred width and
  backend fall back to defaults once, the same call made when the `ZarrOpenBehavior` values were not migrated at 0.7.
  Depends on all four other modules – the batteries-included artifact.

Dependency graph: `n5`, `zarrjava`, `fiji` each → `imglib2`; `fiji-ui` → {`imglib2`, `n5`, `zarrjava`, `fiji`}. Backends
are selected at runtime (`OmeZarrBackend`), so `fiji` needs at least one backend on the classpath at runtime even
though it doesn't depend on one.

**`fiji` and `fiji-ui` declare every artifact Fiji ships as `provided`** (PR #177). Our `ome-zarr-*` modules and all
dependencies of the library modules stay `compile`. As a result, `fiji-ui` tests get `udunits` 5.9.1 (via `zarr-java`)
instead of Fiji's 4.3.18. Do not pin it in the root pom: that would also change what `ome-zarr-zarrjava` is tested with.

A sixth, non-published module **`ome-zarr-coverage-report`** only runs `jacoco:report-aggregate` to produce a
cross-module coverage report for SonarCloud; it joins the reactor solely under the `coverage` profile.

**Shared test code and resources** live once under `test-shared/` at the repo root, wired into every module by
`build-helper-maven-plugin` (`add-test-source`) and `<testResources>` in the parent pom:

- `test-shared/java/` – `ZarrTestUtils` (at the `ome.zarr` root) and `PyramidBackendTestBase` (at `ome.zarr.imglib2`),
  the shared backend test base subclassed by the n5/zarrjava/fiji suites.
- `test-shared/resources/` – sample OME-Zarr datasets (`ome/zarr/testdata/…`) and `logback-test.xml`.

`ZarrTestUtils.resourcePath()` resolves resources to a real filesystem `Path`, so they are copied into each module's
`target/test-classes` via the shared `<testResources>` (a test-jar would expose them only as `jar:` URLs, which
`Paths.get` rejects) – hence the shared-source approach rather than a published test-jar.
