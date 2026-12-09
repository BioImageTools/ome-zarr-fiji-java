[![Build Status](https://github.com/BioImageTools/ome-zarr-fiji-java/actions/workflows/build.yml/badge.svg)](https://github.com/BioImageTools/ome-zarr-fiji-java/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/License-BSD%202--Clause-orange.svg)](https://opensource.org/licenses/BSD-2-Clause)
[![DOI](https://zenodo.org/badge/917660609.svg)](https://doi.org/10.5281/zenodo.19567191)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=BioImageTools_ome-zarr-fiji-java&metric=coverage)](https://sonarcloud.io/summary/overall?id=BioImageTools_ome-zarr-fiji-java)
[![Lines of Code](https://sonarcloud.io/api/project_badges/measure?project=BioImageTools_ome-zarr-fiji-java&metric=ncloc)](https://sonarcloud.io/summary/overall?id=BioImageTools_ome-zarr-fiji-java)

<img align="right" width="200" src="doc/logo/logo-zarr.png" alt="OME-Zarr for Fiji logo">

### Table of contents

- [About](#about)
- [Features](#features)
    - [How to open an OME-Zarr](#how-to-open-an-ome-zarr)
        - [Drag & Drop of local OME-Zarr folders, `.ozx` archives and URIs](#drag--drop-of-local-ome-zarr-folders-ozx-archives-and-uris)
        - [Copy & Paste of OME-Zarr URIs (local folder, http, https, s3)](#copy--paste-of-ome-zarr-uris-local-folder-http-https-s3)
        - [Open via menu (local folders and `.ozx` archives)](#open-via-menu-local-folders-and-ozx-archives)
        - [Open as `Dataset` (scripting)](#open-as-dataset-scripting)
        - [Fiji links (`fiji://`)](#fiji-links-fiji)
        - [AWS profiles (private buckets, non-AWS S3 endpoints)](#aws-profiles-private-buckets-non-aws-s3-endpoints)
    - [Opening Behavior Settings](#opening-behavior-settings)
        - [Default opening behavior](#default-opening-behavior)
            - [Selection dialog (Ask me every time)](#selection-dialog-ask-me-every-time)
        - [Maximum width](#maximum-width)
        - [Reader backend](#reader-backend)
    - [Scriptlet support](#scriptlet-support)
    - [What is read and displayed](#what-is-read-and-displayed)
        - [Multi-resolution vs. single-resolution](#multi-resolution-vs-single-resolution)
        - [Supported OME-Zarr versions](#supported-ome-zarr-versions)
        - [Read channel information from OME-Zarr metadata](#read-channel-information-from-ome-zarr-metadata)
        - [Label images](#label-images)
        - [Dual dataset view](#dual-dataset-view)
- [Known issues](#known-issues)
- [Example data](#example-data)
- [Availability](#availability)
    - [Fiji Update Site](#fiji-update-site)
    - [Manual installation](#manual-installation)
        - [Third-party jars](#third-party-jars)
- [For developers](#for-developers)
- [History](#history)

# About

A convenience layer for using **OME-Zarr** in Fiji/ImageJ. Open a dataset the way you would open any image: drag it
in, paste a URI, use the menu, or call it from a script. Support local and remote (https/s3) stores, as well as zipped
OME-Zarr archives (`.ozx`, read by the default zarr-java [reader backend](#reader-backend)).

If the dropped / pasted / linked target is not recognized as a **OME-Zarr v0.3 - v0.6** resource, it does nothing.
OME-Zarr v0.6 images and scenes are read by the zarr-java [reader backend](#reader-backend) only; scenes are shown in
BigDataViewer only.

# Features

## How to open an OME-Zarr

### Drag & Drop of local OME-Zarr folders, `.ozx` archives and URIs

Drop a local OME-Zarr folder, an `.ozx` archive or an OME-Zarr URI onto Fiji. What happens next is set in the
[Opening Behavior Settings](#opening-behavior-settings).

Dropping onto the image area of a BigDataViewer window opened by this plugin instead adds the OME-Zarr to that
window, e.g., to overlay a segmentation on the raw data. This does not depend on the opening behavior settings.

Below, `logo_spots.ome.zarr` is dropped onto Fiji and opens in BigDataViewer. `logo_labels.ome.zarr` is then dropped
onto that window and shows up there as a second source, overlaid on the spots:

<img src="doc/readme/dnd_bdv.gif" width="640" alt="Dragging an OME-Zarr onto an open BigDataViewer window adds it to that window">

### Copy & Paste of OME-Zarr URIs (local folder, http, https, s3)

* Supports local paths, http(s) URLs, and `s3://` URIs
    * Public (anonymous) S3 buckets work out of the box, e.g.
      `s3://janelia-cosem-datasets/jrc_mus-choroid-plexus-3/jrc_mus-choroid-plexus-3.zarr/recon-1/em/fibsem-uint8`.
    * Private buckets, S3 storage outside amazonaws.com and multiple accounts: choose a
      [named AWS profile](#aws-profiles-private-buckets-non-aws-s3-endpoints); region, endpoint and keys then come from it.
    * Without a chosen profile, your ambient AWS credentials are used (environment variables, `~/.aws/credentials`,
      instance profile, etc.), falling back to anonymous access; the region is then always `us-east-1`.
* Three entry points:
    * Paste with `CTRL` / `CMD` / `SHIFT` + `V` (requires FIJI latest)
    * Paste via menu: Plugins -> OME-Zarr -> Paste OME-Zarr URI
    * Paste via button in FIJI: ![fiji_paste_button.png](doc/readme/fiji_paste_button.png)

### Open via menu (local folders and `.ozx` archives)

`File -> Import -> OME-Zarr...` opens a folder chooser. The selected folder is checked for Zarr metadata and then opened
with the same opening behavior, resolution and reader backend as drag & drop and paste. Being a single-parameter SciJava
command, it is macro-recordable:

```
run("OME-Zarr...", "directory=/path/to/image.ome.zarr");
```

`File -> Import -> OME-Zarr Archive (.ozx)...` does the same for a zipped OME-Zarr archive, with a file chooser:

```
run("OME-Zarr Archive (.ozx)...", "archive=/path/to/image.ozx");
```

The two are separate entries because a file chooser picks either folders or files, never both. Archives are read by
the zarr-java [reader backend](#reader-backend), the default. With N5 selected, opening an archive shows a message
telling you to switch.

Only local folders and files can be chosen here; for http(s) and `s3://` locations use copy & paste.

### Open as `Dataset` (scripting)

`Plugins -> OME-Zarr -> Open OME-Zarr as Dataset` takes the location as a single line of text and hands the image back
as a `Dataset` output, so a macro or script can keep working with it:

```
run("Open OME-Zarr as Dataset", "uri=/path/to/image.ome.zarr");
```

Unlike the `File -> Import` entry it accepts local paths, `file:` and `http(s):` URIs, and it always produces a
`Dataset` instead of following the configured open behavior. The reader backend still comes from the
settings. `s3://` is not supported here. The command opens no dialog and does not display the image.

### Fiji links (`fiji://`)

A `fiji://` link on a web page opens an OME-Zarr in Fiji, honoring the same
[default opening behavior](#default-opening-behavior) as drag & drop and paste. It needs Fiji-Latest with the [OME-Zarr update site](#fiji-update-site). A link such as

```
fiji://open/url?p=https://livingobjects.ebi.ac.uk/idr/zarr/v0.5/idr0033A/BR00109990_C2.zarr/0
```

opens that dataset. Use `open/file?p=` for a local path and `open/source?p=` to let Fiji detect the source type.
`s3://` targets do **not** work through links — paste those instead ([see above](#copy--paste-of-ome-zarr-uris-local-folder-http-https-s3)).

What a click does currently depends on the operating system:

| OS             | Fiji not running             | Fiji already running                |
|----------------|------------------------------|-------------------------------------|
| macOS          | starts Fiji, opens the image | opens the image in the running Fiji |
| Windows, Linux | starts Fiji, opens the image | starts a **second** Fiji            |

This is a known `fiji-links` limitation. Making Windows and Linux reuse the running Fiji, as macOS does, is planned.

Fiji-Latest registers itself for Fiji links automatically. If you have several Fiji installations, or the links do not
work, check the *Enable web links* setting in `Edit -> Options -> Desktop...`:

* **Windows, Linux:** *Enable web links* is a checkbox. Tick it in the Fiji installation that should handle the links.
* **macOS:** the dialog only reports that web links are always enabled. There is nothing to change. With several
  installations, the link opens whichever one macOS has associated with `fiji://`.

See [doc/fiji-links-demo.html](https://htmlpreview.github.io/?https://raw.githubusercontent.com/BioImageTools/ome-zarr-fiji-java/main/doc/fiji-links-demo.html)
for a page with clickable examples of each form.

Fiji links in action:

* [OME-NGFF samples](https://idr.github.io/ome-ngff-samples/): the Fiji icon next to each dataset opens it in Fiji.

  <img src="doc/readme/fiji_link_ngff_samples.png" width="469" alt="A dataset row on the OME-NGFF samples page with its viewer icons, the Fiji icon last">
* [OME-NGFF Validator](https://ome.github.io/ome-ngff-validator/?source=https://livingobjects.ebi.ac.uk/idr/zarr/v0.5/idr0062A/6001240_labels.zarr):
  the Fiji icon under *Open with* opens the validated dataset in Fiji.

  <img src="doc/readme/fiji_link_ngff_validator.png" width="517" alt="The OME-NGFF Validator page with the Fiji icon under Open with">

### AWS profiles (private buckets, non-AWS S3 endpoints)

Credentials are expected to live in the standard AWS files. Define a profile like this:

```
# ~/.aws/config
[profile my_profile]
endpoint_url = https://s3.example.org
region = us-east-1

# ~/.aws/credentials
[my_profile]
aws_access_key_id = ...
aws_secret_access_key = ...
```

Then choose `my_profile` as *AWS profile for s3:// locations* in `Plugins > OME-Zarr > Settings > S3 Settings`. The
list shows every profile defined in these two files.
The next pasted `s3://` URI uses its `endpoint_url`, `region` and keys without needing a restart of Fiji.
A profile without `region` uses `us-east-1`.
A profile without keys falls back to anonymous access. 
*No profile* uses the profile named by the `AWS_PROFILE` environment variable at Fiji start (e.g.
`AWS_PROFILE=my_profile ./fiji`), else the `default` profile, always with region `us-east-1`. Choose `default` in the
list to use its own `region`.

<img src="doc/readme/s3_settings.png" width="640" alt="The S3 Settings dialog with the AWS profile choice">

## Opening Behavior Settings

`Plugins -> OME-Zarr -> Settings -> Opening Behavior Settings` sets three things, kept across Fiji sessions: the
[default opening behavior](#default-opening-behavior), the [maximum width](#maximum-width) and the
[reader backend](#reader-backend). They apply to drag & drop, copy & paste,
`File -> Import -> OME-Zarr...` and `fiji://` links.

### Default opening behavior

What Fiji does with a dropped / pasted / linked OME-Zarr. The options shipped here are:

* **Ask me every time** (initial default): shows the [selection dialog](#selection-dialog-ask-me-every-time), where you
  pick one of the options below.
* **ImageJ (matching resolution)**: opens the highest single-resolution level that is not wider
  than the [maximum width](#maximum-width). This avoids loading excessively large images.
* **ImageJ (highest resolution)**: opens the highest-resolution level in ImageJ.
* **BigDataViewer (new window)**: opens all resolution levels as a multi-resolution source in a new BigDataViewer
  window. This is useful for large OME-Zarrs.
  Channel names, colors, contrast limits, and the time point are
  [taken from the OME-Zarr metadata](#read-channel-information-from-ome-zarr-metadata), if available.
* **BigDataViewer (add to active window)**: adds the image as a multi-resolution source to the BigDataViewer
  window that had focus most recently, e.g., to overlay a segmentation on the raw data. Opens a new BigDataViewer
  window if none is open, or if an ImageJ image window had focus after it.
* **Labkit**: opens the image in [Labkit](https://imagej.net/plugins/labkit/) for pixel classification. It asks which
  resolution level to segment, preselecting the one the [maximum width](#maximum-width) selects, but displays the full
  multi-resolution image within its BigDataViewer.
* **N5 importer dialog**: opens the N5 import dialog at the dropped OME-Zarr. It lists the resolution levels, lets you
  choose one, possibly crop it, and opens it in ImageJ.
* **N5 viewer dialog**: opens the N5 viewer dialog at the dropped OME-Zarr. It lists the resolution levels, lets you
  choose one or the full pyramid, and opens it in BigDataViewer.
* **Script editor**: runs a [user script](#scriptlet-support) (e.g., a macro) on the dropped OME-Zarr, so you can
  define your own action.

The list is not fixed: any Fiji plugin can [register its own opener](doc/DEVELOPERS.md#registering-your-own-opener),
and it then appears here and in the dialog next to the built-in ones.

#### Selection dialog (Ask me every time)

<img src="doc/readme/dialog.png" width="164" alt="The opening-selection dialog with its question above eight openers and the help button">

The dialog shows one icon button per registered opener, i.e., the options above, plus a help button. It stays open
until you pick one, press Esc or close it.

### Maximum width

The maximum image width, in pixels, for **ImageJ (matching resolution)** (default: 1000). Fiji picks the highest
resolution level of the pyramid whose width is at or below this value. If no level is narrow enough, Fiji asks whether
to open the smallest one anyway.

### Reader backend

We support two backends for reading OME-Zarrs:

* [Zarr-java](https://github.com/zarr-developers/zarr-java) (default)
    * may be a bit quicker when opening remote resources.
    * supports OME-Zarr v0.4 – v0.6, not v0.3, and is the only one that reads v0.6.
* [N5 library](https://github.com/saalfeldlab/n5)
    * shipped with Fiji, and the only one that reads OME-Zarr v0.3.

## Scriptlet support

* Users can run a script on the OME-Zarr, via the **Script editor** opening behavior. The script resource can be a file
  and can be set in the `Plugins -> OME-Zarr -> Settings -> User Script Settings` menu.
* If no script is set, the script editor opens with a default script.

## What is read and displayed

### Multi-resolution vs. single-resolution

* Users can drag & drop / copy & paste a top-level OME-Zarr folder, which contains a multi-resolution dataset. It will
  be opened as multi-resolution data.
* Users can also drag & drop / copy & paste a subfolder of the top-level OME-Zarr folder (i.e., single-resolution data).

### Supported OME-Zarr versions

| OME-Zarr                                               | Zarr | Supported                                               |
|--------------------------------------------------------|------|---------------------------------------------------------|
| [v0.6](https://ngff.openmicroscopy.org/specifications/0.6/index.html) | v3   | ✓ [zarr-java backend](#reader-backend) only            |
| [v0.5](https://ngff.openmicroscopy.org/0.5/index.html) | v3   | ✓                                                      |
| [v0.4](https://ngff.openmicroscopy.org/0.4/index.html) | v2   | ✓                                                      |
| [v0.3](https://ngff.openmicroscopy.org/0.3/index.html) | v2   | ✓ [N5 backend](#reader-backend) only, i.e. Fiji-Latest |
| ≤ v0.2                                                 | v2   | ✗                                                      |

Images may be 2D (xy), 3D (xyc, xyt, xyz), 4D (xyct, xyzc, xyzt) or 5D (xyzct).

| Feature                                                              | Supported                                                                            |
|----------------------------------------------------------------------|--------------------------------------------------------------------------------------|
| Multiscale images (resolution pyramids)                              | ✓                                                                                   |
| Single-scale images (one level of a pyramid, or a bare array)        | ✓ see [below](#multi-resolution-vs-single-resolution)                               |
| Zipped OME-Zarr archives (`.ozx`)                                    | ✓ zarr-java backend only                                                            |
| `multiscales` metadata: resolution levels, axis scales, units        | ✓                                                                                   |
| `omero` metadata: channel names, colors, contrast limits, time point | ✓ see [below](#read-channel-information-from-ome-zarr-metadata)                     |
| Labels                                                               | ✓ see [below](#label-images)                                                        |
| v0.6 `coordinateTransformations` (translation, rotation, affine)     | ✓ zarr-java backend, in BigDataViewer only; displacements etc. are skipped          |
| High-content screening (HCS): plates and wells                       | ✗                                                                                   |
| bioformats2raw layout (several images in one Zarr)                   | ✗                                                                                   |
| Scenes (OME-Zarr v0.6)                                               | ✓ zarr-java backend, in BigDataViewer only, see [below](#scenes)                    |

### Scenes

An OME-Zarr v0.6 scene is a group whose metadata places several images in a common coordinate system, e.g. tiles of a
stitched acquisition. Opening it in BigDataViewer shows all of its images, each at its place in the scene's first
coordinate system. The ImageJ options cannot show a scene; they list the images instead, which can then be opened one
at a time. Images that the scene's transformations cannot place (e.g. only through a displacement field) are left out,
with a warning in the log. Label images of a scene's images are not shown.

### Read channel information from OME-Zarr metadata

* **BigDataViewer**: the channel names, colors, contrast limits and their active/inactive state are taken from the
  OME-Zarr metadata, if available. The time point is also set to the one specified in the metadata, if available.
* **ImageJ**: each channel's color becomes its lookup table and its contrast limits its display range, so no
  auto-contrast runs. Channel names, active state and time point are not applied in ImageJ.

![bdv_channel_information.png](doc/readme/bdv_channel_information.png)

### Label images

An image's label images (its `labels` group, e.g. segmentations) are opened along with it:

* **BigDataViewer** (also inside Labkit): each label image is added to the image's window as an extra source, inactive
  at first, named as in the metadata. Each label value gets the color its `image-label` metadata gives it. Values
  without a color get one from the Glasbey on dark palette, and 0 (background) stays transparent. The display range
  filters which label values are shown.

  <img src="doc/readme/bdv_label_image.gif" width="520" alt="BigDataViewer showing IDR's 6001240 image: the side panel opens, the view rotates, the label image 0 is switched on and colored from the Glasbey on dark palette, and finally the two channels are switched off">

* **ImageJ**: each label image opens in a window of its own, at the resolution level that matches the opened image,
  shown as plain grey values. The window title names the image too, e.g. `raw/labels (R=1/2)` for the label image
  `labels` of the image `raw`. To color them, apply a LUT such as **Image > Lookup Tables > glasbey_on_dark** and set
  the display range to cover the label values (**Image > Adjust > Brightness/Contrast… > Set**).

  <img src="doc/readme/imagej_label_image.gif" width="562" alt="Two ImageJ windows moving through the z slices together: IDR's 6001240 image (left) and its label image 0 in a window of its own, shown as grey values (right)">

Not supported yet: label images inside `.ozx` archives. With the zarr-java backend, label images of OME-Zarr v0.4 are
shown as grey values, since their `image-label` metadata is read for v0.5 and later only.

### Dual dataset view

* Fiji memorizes the full context of a drag & dropped / copy & pasted OME-Zarr. That said, even if the OME-Zarr is
  opened as a particular resolution in ImageJ via drag & drop / copy & paste, one can still open it in BigDataViewer
  using all resolution pyramids (via `Plugins > OME-Zarr > Open Current OME-Zarr Image in BigDataViewer`).
* Or the opposite, even if the dropped / pasted OME-Zarr has right away landed in BigDataViewer, it is possible to
  display a particular resolution of it as Dataset in ImageJ (via `Plugins > OME-Zarr > Open Current OME-Zarr Image in ImageJ...`).
  Images that support switching resolutions carry `(R=l/n)` in their name to indicate this property, `l`
  being the shown resolution level (1 = highest resolution) and `n` the number of resolution levels.
  The dialog lists every resolution level with its size:<br>
  <img src="doc/readme/open_resolution_level.png" width="621" alt="The Open Current OME-Zarr Image in ImageJ dialog listing three resolution levels with their extents and sizes">
* Both views share the same pixel data, so an edit in ImageJ (e.g. *Edit > Fill*) also shows up in BigDataViewer —
  once you move to another channel, slice or time point in ImageJ and BigDataViewer redraws (e.g. after panning).
  Only the edited resolution level changes, and edits live in memory only: they are not saved to the OME-Zarr and
  may be lost when Fiji frees memory.
* To sum it up, once OME-Zarr is in Fiji, users don't have to drop / paste it again to display it differently. This is a
  great way to save RAM (memory) on your computer.

# Known issues

* Reading of OME-Zarrs version <= 0.2 is not supported. The zarr-java backend reads OME-Zarr v0.4 – v0.6 but not v0.3;
  the N5 backend reads v0.3 – v0.5 but not v0.6.
* The rotations and affines of OME-Zarr v0.6 are applied in BigDataViewer only. ImageJ shows the image unrotated, with
  the pixel size of its resolution level.
* Several features need Fiji-Latest. If you hit one of them on Fiji-Stable, please switch to
  [Fiji-Latest](https://imagej.net/software/fiji/downloads).

| Feature                                       | Fiji-Latest | Fiji-Stable | Why                                                                                                                                                                      |
|-----------------------------------------------|:-----------:|:-----------:|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Drag & drop, dialogs, opening in ImageJ / BDV |     ✓      |     ✓      |                                                                                                                                                                          |
| zarr-java backend (the default)               |     ✓      |     ✓      | shipped via the OME-Zarr update site                                                                                                                                     |
| N5 backend, and thus OME-Zarr v0.3            |     ✓      |     ✗      | Fiji-Stable's N5 jars are too old. Updating them by hand (see [manual installation](#n5-backend)) works but breaks other plugins that depend on N5, e.g. **BigStitcher** |
| `s3://` URIs                                  |     ✓      |     ✗      | no AWS SDK in Fiji-Stable; reported as a message when you try                                                                                                            |
| Paste with `CTRL` / `CMD` / `SHIFT` + `V`     |     ✓      |     ✗      | the keyboard hook needs a newer SciJava; use the menu or the toolbar button instead                                                                                      |
| `fiji://` links                               |     ✓      |     ✗      | the handler (`fiji-links`) ships with Fiji-Latest only                                                                                                                   |
| Blosc-compressed OME-Zarrs on macOS           |     ✓      |     ✗      | the older stack cannot load the native Blosc library                                                                                                                     |

# Example data

* There are some OME-Zarr example datasets in the image data repository. You can download them
  from [here](https://idr.github.io/ome-ngff-samples/) to your local machine to test the drag & drop.
* A zipped OME-Zarr archive (`.ozx`, 38 MB): [6001240.ozx](https://static.webknossos.org/misc/6001240.ozx).
  Open it with `File -> Import -> OME-Zarr Archive (.ozx)...`, or drag & drop the downloaded file. Archives are
  read by the zarr-java backend only.

# Availability

## Fiji Update Site

Enable the Fiji update site [OME-Zarr](https://sites.imagej.net/OME-Zarr/) in the
`Help -> Update -> Manage Update Sites`:

![update_site.png](doc/readme/update_site.png)

## Manual installation

Check out the repo and compile with:

```
mvn clean package
```

All jars mentioned below go into your Fiji installation's `jars` folder, unless noted otherwise.

The build is a multi-module reactor and produces five jars — one per module. Copy **all five** into that `jars` folder:

* `ome-zarr-imglib2/target/ome-zarr-imglib2-<version>.jar`
* `ome-zarr-n5/target/ome-zarr-n5-<version>.jar`
* `ome-zarr-zarrjava/target/ome-zarr-zarrjava-<version>.jar`
* `ome-zarr-fiji/target/ome-zarr-fiji-<version>.jar`
* `ome-zarr-fiji-ui/target/ome-zarr-fiji-ui-<version>.jar`

### Third-party jars

On top of those five, a number of third-party `.jar` files are needed. Which ones depends on the
[reader backend](#reader-backend) you want to use:

* **N5 backend** needs the N5 library stack (`n5`, `n5-universe`, `n5-zarr`) plus the Fiji
  plugin `n5-viewer_fiji`.
    * **Fiji-Latest** ships these artifacts, so there is usually nothing to do.
    * **Fiji-Stable** ships older versions that have to be updated to the ones listed below. Be aware that other Fiji
      plugins depend on N5 as well, e.g. BigStitcher. Thus, updating the N5 jars in a Fiji-Stable installation may
      break them. If you can, use Fiji-Latest, or keep a separate Fiji installation for OME-Zarr work.
* **zarr-java backend** (the default) needs `zarr-java` 0.6.0 and two of its dependencies (the Blosc codec and a
  Jackson module), none of which Fiji ships.

#### N5 backend

* [n5-4.0.1](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5/4.0.1/n5-4.0.1.jar)
* [n5-aws-s3-5.0.1](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-aws-s3/5.0.1/n5-aws-s3-5.0.1.jar)
* [n5-blosc-2.0.0](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-blosc/2.0.0/n5-blosc-2.0.0.jar)
* [n5-google-cloud-6.0.1](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-google-cloud/6.0.1/n5-google-cloud-6.0.1.jar)
* [n5-hdf5-3.0.0](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-hdf5/3.0.0/n5-hdf5-3.0.0.jar)
* [n5-ij-5.0.0](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-ij/5.0.0/n5-ij-5.0.0.jar)
* [n5-imglib2-8.0.0](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-imglib2/8.0.0/n5-imglib2-8.0.0.jar)
* [n5-universe-3.0.2](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-universe/3.0.2/n5-universe-3.0.2.jar)
* [n5-zarr-2.0.1](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-zarr/2.0.1/n5-zarr-2.0.1.jar)
* [n5-zstandard-2.0.0](https://maven.scijava.org/repository/releases/org/janelia/n5-zstandard/2.0.0/n5-zstandard-2.0.0.jar)
* [n5-viewer_fiji-6.2.0](https://maven.scijava.org/repository/releases/org/janelia/saalfeldlab/n5-viewer_fiji/6.2.0/n5-viewer_fiji-6.2.0.jar) —
  goes into `plugins`, not `jars`, because it is itself a Fiji plugin

#### zarr-java backend

* [zarr-java-0.6.0](https://repo1.maven.org/maven2/dev/zarr/zarr-java/0.6.0/zarr-java-0.6.0.jar)
* [blosc-java-0.3-1.21.6](https://repo1.maven.org/maven2/com/scalableminds/blosc-java/0.3-1.21.6/blosc-java-0.3-1.21.6.jar) —
  dependency of `zarr-java` (Blosc codec)
* [jackson-datatype-jdk8-2.21.7](https://repo1.maven.org/maven2/com/fasterxml/jackson/datatype/jackson-datatype-jdk8/2.21.7/jackson-datatype-jdk8-2.21.7.jar) —
  dependency of `zarr-java`

Delete older versions of an artifact when you add a newer one.

Note that two options of the [dialog](#selection-dialog-ask-me-every-time) — the ones opening the **N5 Importer** and the **N5 Viewer** —
are implemented using `n5-ij` and `n5-viewer_fiji`, so the N5 jars are also needed when the zarr-java
backend is selected.

# For developers

[**doc/DEVELOPERS.md**](doc/DEVELOPERS.md) covers using this project as a library rather than as a plugin:

* [which of the five modules to depend on](doc/DEVELOPERS.md#which-module-do-i-depend-on)
* [`PyramidContents<T>`](doc/DEVELOPERS.md#reading-a-dataset-pyramidcontentst), the object you get after reading, and
  its lazy cell images
* [one read, two views](doc/DEVELOPERS.md#one-read-two-views) — the same pyramid in ImageJ and in BigDataViewer
* [opening with the user's settings](doc/DEVELOPERS.md#opening-the-way-the-user-configured-it) from your own plugin
* [registering your own opener](doc/DEVELOPERS.md#registering-your-own-opener)

# History

* 2025: Moved under this github organization
  from [previous URL https://github.com/xulman/ome-zarr-fiji-ui](https://github.com/xulman/ome-zarr-fiji-ui). Code state
  is [here](https://github.com/BioImageTools/ome-zarr-fiji-java/releases/tag/ome-zarr-fiji-java-0.2.0).
* 2024: Project revamped and based solely on [the suite of libs around the N5](https://github.com/saalfeldlab/n5).
* 2024:
  [OME-NGFF Workflows Hackathon 2024](https://biovisioncenter.notion.site/OME-NGFF-Workflows-Hackathon-2024-dde32a032adf49b4a53b4b014586b678)
  in Zurich.
* 2024: [CZI grant about "OME-Zarr Support for Java/Fiji"](https://chanzuckerberg.com/eoss/proposals/?cycle=6) landed
  at [CEITEC](https://www.ceitec.eu/).
* 2023: Changes in the [scijava land](https://github.com/scijava) towards more generic drag & drop handlers.
* 2022: It started at
  the ["Fiji + NGFF Hackathon" in Prague](https://forum.image.sc/t/fiji-ngff-hackathon-sep-2022-prague-cze/69191). Code
  state is [here](https://github.com/BioImageTools/ome-zarr-fiji-java/releases/tag/2022-Prague-hackathon) and version
  with revived code demo
  is [here](https://github.com/BioImageTools/ome-zarr-fiji-java/releases/tag/revived-prague-code-demo).
