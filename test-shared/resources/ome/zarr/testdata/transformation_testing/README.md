# Transformation Test OME-Zarr Datasets

Six 2D datasets (OME-Zarr v0.6, Zarr v3) with the same pixels, the Shepp-Logan phantom, that differ only in the
multiscales-level coordinate transformation from the intrinsic `physical` coordinate system to `world`:

* `no_transformation.ome.zarr` → none (no `world` coordinate system at all)
* `rotation_90_clockwise.ome.zarr` → `rotation` by 90° clockwise about the origin
* `translation_x.ome.zarr` → `translation` by 32 in x
* `translation_y.ome.zarr` → `translation` by 32 in y
* `shear_45.ome.zarr` → `affine` shearing x by 45° (x' = x + y)
* `scale_0.5.ome.zarr` → `scale` by 0.5 in y and x

Each dataset stores:

* A single 2D image (Y × X), uint8
* 2 resolution levels, 256 × 256 and 128 × 128 (averaged 2 × 2)

The multiscales `name` of each dataset is its transformation (e.g. `shear_45`), so the datasets can be told apart in the
BigDataViewer sources panel when they are shown together.

## Purpose

These datasets test that a reader applies the OME-Zarr v0.6 (RFC-5) transformations of the `multiscales` entry, one
transformation type per dataset. They follow the layout of the
[RFC-5 transform test data](https://radosgw.public.os.wwu.de/rfc5-transform-test-data), but are small enough for the
repository.

## How to Reproduce

To recreate the datasets, first create a Conda environment using the provided `conda.yml`:

```bash
conda env create -f conda.yml
conda activate ome-zarr-test
```

Then, run the dataset creation script:

```bash
python create_transformations.py
```
