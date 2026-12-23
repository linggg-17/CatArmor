# Texture format

One texture holds one armor piece. Clients without the shader use it as an ordinary armor texture, clients with the shader read the 3D model out of it.

- The width is a power of two. The size is free otherwise, because vanilla armor uses relative UVs.
- **Lower half:** the flat armor in the vanilla layout.
- **Upper half:** data, then the texels of the 3D model. Vanilla keeps the head there, which chestplates, leggings and boots never draw.
- Data is stored in RGB, 24 bits per pixel, in reading order from the top left. Alpha is always 255 so image optimizers cannot drop the colors.

## Header

| Pixel | Content |
|---|---|
| 0, 1 | `0xCA7A12`, `0x3DA202` |
| 2 | version << 8 \| piece (0 chestplate, 1 leggings, 2 boots) |
| 3 + 7n | cluster n, see below |

There are six clusters: center top, center bottom, right top, right bottom, left top, left bottom. Center is the body or waist, right and left are arms or legs. The top face of a vanilla limb draws the first cluster of the pair and the bottom face the second. The encoder divides the cubes so that the GPU has the least work.

| Cluster pixel | Content |
|---|---|
| 0 | first pixel of its cubes |
| 1 | number of cubes |
| 2, 3, 4 | bounding box on x, y, z: low << 12 \| high, each (v + 128) * 16 |
| 5, 6 | how far the armor reaches from the vertical line through corner 0 << 12 \| 1, and 2 << 12 \| 3, in 1/16 |

Coordinates are Blockbench pixels relative to the pivot of the bone.

## Cube, 32 pixels

| Pixel | Content |
|---|---|
| 0, 1 | rough upright box, low and high corner, 8 bits per axis across the cluster box |
| 2, 3 | center, 3 x 16 bits, (v + 128) * 256 |
| 4, 5 | half size, 3 x 16 bits, v * 512 |
| 6, 7 | rotation, x y z of a quaternion with w >= 0, 3 x 16 bits, (v + 1) * 32767 |
| 8 + 4f | face f: west, east, down, up, north, south |

| Face pixel | Content |
|---|---|
| 0 | tile position in the texture, x << 12 \| y |
| 1, 2 | UV start and UV end inside the tile, u << 12 \| v, in 1/16 pixel |
| 3 | frames << 9 \| ticks per frame << 1 \| UV turned by 90 degrees. 0: no face |

Animation frames lie next to each other from left to right and wrap at the right edge.

Alpha of a texel: 255 solid, 254 glowing, 0 hole.
