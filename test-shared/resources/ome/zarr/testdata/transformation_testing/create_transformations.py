###
# #%L
# OME-Zarr extras for Fiji
# %%
# Copyright (C) 2022 - 2026 SciJava developers
# %%
# Redistribution and use in source and binary forms, with or without
# modification, are permitted provided that the following conditions are met:
#
# 1. Redistributions of source code must retain the above copyright notice,
#    this list of conditions and the following disclaimer.
# 2. Redistributions in binary form must reproduce the above copyright notice,
#    this list of conditions and the following disclaimer in the documentation
#    and/or other materials provided with the distribution.
#
# THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
# AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
# IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
# ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
# LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
# CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
# SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
# INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
# CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
# ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
# POSSIBILITY OF SUCH DAMAGE.
# #L%
###
import numpy as np
import zarr
from skimage.data import shepp_logan_phantom
from skimage.transform import resize

# The multiscales-level transformation of each dataset, mapping the "physical"
# coordinate system (where the dataset scales lead) to "world". Matrices are in
# zarr axis order (y, x); None means the dataset carries no such transformation.
TRANSFORMATIONS = {
    "no_transformation": None,
    "rotation_90_clockwise": {
        "type": "rotation",
        "rotation": [[0.0, 1.0], [-1.0, 0.0]],
    },
    "translation_x": {
        "type": "translation",
        "translation": [0.0, 32.0],
    },
    "translation_y": {
        "type": "translation",
        "translation": [32.0, 0.0],
    },
    "shear_45": {
        "type": "affine",
        "affine": [[1.0, 0.0, 0.0], [1.0, 1.0, 0.0]],
    },
    "scale_0.5": {
        "type": "scale",
        "scale": [0.5, 0.5],
    },
}

SIZE = 256
AXES = [{"name": "y", "type": "space"}, {"name": "x", "type": "space"}]


def phantom_levels():
    """The Shepp-Logan phantom as uint8 at SIZE x SIZE and, averaged 2 x 2, at half that."""
    level0 = (resize(shepp_logan_phantom(), (SIZE, SIZE), anti_aliasing=True) * 255).round().astype(np.uint8)
    level1 = level0.reshape(SIZE // 2, 2, SIZE // 2, 2).mean(axis=(1, 3)).round().astype(np.uint8)
    return [level0, level1]


def multiscales(name, transformation):
    datasets = [
        {
            "path": f"s{level}",
            "coordinateTransformations": [
                {
                    "type": "scale",
                    "input": {"path": f"s{level}"},
                    "output": {"name": "physical"},
                    "scale": [float(2 ** level)] * 2,
                }
            ],
        }
        for level in range(2)
    ]
    entry = {
        "name": name,
        "coordinateSystems": [{"name": "physical", "axes": AXES}],
        "datasets": datasets,
    }
    if transformation is not None:
        entry["coordinateSystems"].append({"name": "world", "axes": AXES})
        entry["coordinateTransformations"] = [
            {**transformation, "name": name, "input": {"name": "physical"}, "output": {"name": "world"}}
        ]
    return {"ome": {"version": "0.6", "multiscales": [entry]}}


def create_transformation_datasets():
    """
    Writes one OME-Zarr v0.6 dataset (Zarr v3) per entry of TRANSFORMATIONS,
    named <key>.ome.zarr. Each holds the Shepp-Logan phantom (uint8, Y x X) at
    256 x 256 and 128 x 128, and is named after its transformation, so the
    datasets can be told apart in the BigDataViewer sources panel.
    """
    levels = phantom_levels()
    for name, transformation in TRANSFORMATIONS.items():
        root = zarr.open_group(f"{name}.ome.zarr", mode="w", zarr_format=3,
                               attributes=multiscales(name, transformation))
        for level, data in enumerate(levels):
            array = root.create_array(f"s{level}", shape=data.shape, dtype=data.dtype, chunks=data.shape,
                                      dimension_names=["y", "x"])
            array[:] = data
        print(f"OME-Zarr v0.6 written to {name}.ome.zarr")


if __name__ == "__main__":
    create_transformation_datasets()
