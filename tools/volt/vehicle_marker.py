#!/usr/bin/env python3
"""Generates the Volt "mini car" position marker for the drape Arrow3d renderer.

Outputs into data/symbols/default/ (or the folder given as the first argument):
  car.obj         textured top-view car mesh (positions, normals, planar UVs)
  car_shadow.obj  flat silhouette + soft ring; u = intensity (used for shadow, outline and halo)
  car.png         albedo texture in neutral greys; the engine multiplies it by the vehicle color

Coordinate system expected by Arrow3d: x right, y forward, -z towards the viewer. One unit is
kArrowSize (12 dp) before zoom scaling. The default arrow spans y in [-1.0, 2.27]; the car keeps a
similar extent so the routing offsets computed for the arrow stay valid.

Only the Python standard library is used, so the assets can be regenerated anywhere:
  python3 tools/volt/vehicle_marker.py
"""

import math
import os
import struct
import sys
import zlib

# Footprint.
HALF_WIDTH = 0.66
Y_REAR = -1.10
Y_FRONT = 2.05
HALF_LENGTH = (Y_FRONT - Y_REAR) / 2.0
Y_CENTER = (Y_FRONT + Y_REAR) / 2.0
END_ROUNDNESS = 5.0  # Superellipse exponent of the nose and tail.

# Heights (positive = towards the viewer, written as -z).
SILL_HEIGHT = 0.10
BODY_HEIGHT = 0.30
CABIN_HEIGHT = 0.26

# Grid resolution of the top surface.
ROWS = 56
COLS = 18

TEX_W = 256
TEX_H = 512
SUPERSAMPLE = 3


def smoothstep(e0, e1, x):
  t = min(1.0, max(0.0, (x - e0) / (e1 - e0)))
  return t * t * (3.0 - 2.0 * t)


def half_width(yn):
  """Half width of the footprint at normalized length yn in [-1, 1] (front = +1)."""
  a = min(1.0, abs(yn))
  w = HALF_WIDTH * (1.0 - a**END_ROUNDNESS) ** (1.0 / END_ROUNDNESS)
  # The nose is slightly narrower than the tail.
  return w * (1.0 - 0.05 * max(0.0, yn) ** 2)


def cabin_profile(yn):
  # Rear window slope, roof, windshield slope.
  return smoothstep(-0.66, -0.40, yn) * (1.0 - smoothstep(0.16, 0.50, yn))


def height(xn, yn):
  ax = min(1.0, abs(xn))
  shoulder = (1.0 - ax**3) ** (1.0 / 3.0)
  ends = (1.0 - min(1.0, abs(yn)) ** 6) ** (1.0 / 6.0)
  body = SILL_HEIGHT + (BODY_HEIGHT - SILL_HEIGHT) * shoulder * ends
  body -= 0.05 * smoothstep(0.45, 1.0, yn)  # Hood dips towards the nose.
  cabin_x = 1.0 - smoothstep(0.60, 0.86, ax)
  return body + CABIN_HEIGHT * cabin_profile(yn) * cabin_x


def surface(xn, yn):
  return (xn * half_width(yn), Y_CENTER + yn * HALF_LENGTH, -height(xn, yn))


def normalize(v):
  n = math.sqrt(v[0] ** 2 + v[1] ** 2 + v[2] ** 2)
  return (v[0] / n, v[1] / n, v[2] / n) if n > 1e-9 else (0.0, 0.0, -1.0)


def cross(a, b):
  return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def surface_normal(xn, yn):
  e = 1e-3
  xn = max(-1.0 + e, min(1.0 - e, xn))
  yn = max(-0.995, min(0.995, yn))
  px0, px1 = surface(xn - e, yn), surface(xn + e, yn)
  py0, py1 = surface(xn, yn - e), surface(xn, yn + e)
  dx = tuple(b - a for a, b in zip(px0, px1))
  dy = tuple(b - a for a, b in zip(py0, py1))
  n = normalize(cross(dx, dy))
  # Top surface faces the viewer (-z).
  return n if n[2] <= 0 else (-n[0], -n[1], -n[2])


def uv(x, y):
  return ((x / HALF_WIDTH + 1.0) / 2.0, (y - Y_REAR) / (Y_FRONT - Y_REAR))


def row_yn(i):
  # Cosine spacing: denser rows near the rounded nose and tail.
  return -math.cos(math.pi * i / ROWS)


def build_mesh():
  verts, uvs, normals, faces = [], [], [], []

  def add(p, n):
    verts.append(p)
    uvs.append(uv(p[0], p[1]))
    normals.append(n)
    return len(verts)

  grid = []
  for i in range(ROWS + 1):
    yn = row_yn(i)
    row = []
    for j in range(COLS + 1):
      xn = -1.0 + 2.0 * j / COLS
      row.append(add(surface(xn, yn), surface_normal(xn, yn)))
    grid.append(row)

  for i in range(ROWS):
    for j in range(COLS):
      a, b, c, d = grid[i][j], grid[i][j + 1], grid[i + 1][j + 1], grid[i + 1][j]
      faces.append((a, c, b))
      faces.append((a, d, c))

  # Side skirt from the outline down to the ground plane.
  for side in (0, COLS):
    xn = -1.0 if side == 0 else 1.0
    for i in range(ROWS):
      y0, y1 = row_yn(i), row_yn(i + 1)
      top0, top1 = surface(xn, y0), surface(xn, y1)
      tangent = (top1[0] - top0[0], top1[1] - top0[1], 0.0)
      out = normalize((tangent[1], -tangent[0], 0.0) if side == COLS else (-tangent[1], tangent[0], 0.0))
      out = normalize((out[0], out[1], -0.25))
      t0 = add(top0, out)
      t1 = add(top1, out)
      b0 = add((top0[0], top0[1], 0.0), out)
      b1 = add((top1[0], top1[1], 0.0), out)
      if side == COLS:
        faces.append((t0, b0, b1))
        faces.append((t0, b1, t1))
      else:
        faces.append((t0, b1, b0))
        faces.append((t0, t1, b1))
  return verts, uvs, normals, faces


def outline(scale, segments=64):
  pts = []
  for k in range(segments):
    t = 2.0 * math.pi * k / segments
    yn = math.sin(t)
    xn = math.cos(t)
    # Map the circle parameter onto the footprint boundary.
    side = 1.0 if xn >= 0 else -1.0
    x = side * half_width(yn) * min(1.0, abs(xn) * 4.0)
    y = Y_CENTER + yn * HALF_LENGTH
    pts.append((x * scale, Y_CENTER + (y - Y_CENTER) * scale))
  return pts


def build_shadow():
  inner = outline(1.0)
  outer = [(x * 1.32, Y_CENTER + (y - Y_CENTER) * 1.18) for x, y in inner]
  verts = [(0.0, Y_CENTER, 0.0)] + [(x, y, 0.0) for x, y in inner] + [(x, y, 0.0) for x, y in outer]
  n = len(inner)
  faces = []
  # vt 1 is intensity 0, vt 2 is intensity 1.
  for k in range(n):
    k1 = (k + 1) % n
    faces.append(((1, 2), (2 + k1, 2), (2 + k, 2)))
    a, b = 2 + k, 2 + k1
    c, d = 2 + n + k1, 2 + n + k
    faces.append(((a, 2), (b, 2), (c, 1)))
    faces.append(((a, 2), (c, 1), (d, 1)))
  return verts, faces


def write_obj(path, verts, uvs, normals, faces):
  with open(path, 'w') as f:
    f.write('# Volt mini car, generated by tools/volt/vehicle_marker.py\n')
    for v in verts:
      f.write('v %.4f %.4f %.4f\n' % v)
    for t in uvs:
      f.write('vt %.4f %.4f\n' % t)
    for n in normals:
      f.write('vn %.4f %.4f %.4f\n' % n)
    for a, b, c in faces:
      f.write('f %d/%d/%d %d/%d/%d %d/%d/%d\n' % (a, a, a, b, b, b, c, c, c))


def write_shadow_obj(path, verts, faces):
  with open(path, 'w') as f:
    f.write('# Volt mini car silhouette, generated by tools/volt/vehicle_marker.py\n')
    for v in verts:
      f.write('v %.4f %.4f %.4f\n' % v)
    f.write('\nvt 0.0 0.0\nvt 1.0 1.0\n\n')
    for face in faces:
      f.write('f ' + ' '.join('%d/%d' % fv for fv in face) + '\n')


# Albedo in linear-ish 0..1 grey levels; multiplied by the vehicle color at render time.
BODY = (0.93, 0.93, 0.95)
GLASS = (0.10, 0.12, 0.16)
GLASS_HIGHLIGHT = (0.22, 0.26, 0.32)
LIGHT_FRONT = (1.0, 1.0, 1.0)
LIGHT_REAR = (0.55, 0.20, 0.22)
TRIM = (0.55, 0.56, 0.60)


def scale(c, k):
  return tuple(min(1.0, v * k) for v in c)


def albedo(xn, yn):
  """Albedo for normalized footprint coordinates, None outside the car."""
  if abs(yn) > 1.0 or abs(xn) > 1.0:
    return None
  ax = abs(xn)
  ay = abs(yn)
  # Panel line along the outline gives a crisp silhouette on any map color.
  if ax > 0.955 or ay > 0.99:
    return TRIM
  # Baked occlusion towards the edges adds depth in the flat 2D view.
  shade = 1.0 - 0.20 * smoothstep(0.72, 0.96, ax) - 0.15 * smoothstep(0.82, 0.99, ay)
  # Windshield: wider at its base, rounded upper corners.
  if 0.17 < yn < 0.47:
    t = (yn - 0.17) / 0.30
    if ax < 0.58 + 0.22 * t - 0.10 * (1.0 - t) ** 4:
      streak = xn + 0.7 * (yn - 0.17)
      return GLASS_HIGHLIGHT if 0.30 < streak < 0.40 else GLASS
  # Rear window: wider towards the tail.
  if -0.64 < yn < -0.42:
    t = (yn + 0.64) / 0.22
    if ax < 0.70 - 0.10 * t:
      return GLASS
  # Side windows along the greenhouse.
  if -0.50 < yn < 0.22 and 0.66 < ax < 0.80:
    return GLASS
  # Headlights.
  if 0.86 < yn < 0.95 and 0.28 < ax < 0.84:
    return LIGHT_FRONT
  # Tail light bar.
  if -0.955 < yn < -0.905 and ax < 0.86:
    return LIGHT_REAR
  # Mirrors.
  if 0.12 < yn < 0.19 and 0.82 < ax:
    return TRIM
  # Roof is slightly brighter than the hood and trunk.
  if -0.42 < yn < 0.17 and ax < 0.66:
    return scale(BODY, 1.03 * shade)
  return scale(BODY, shade)


def write_png(path, width, height, rows):
  def chunk(tag, data):
    c = struct.pack('>I', len(data)) + tag + data
    return c + struct.pack('>I', zlib.crc32(tag + data) & 0xFFFFFFFF)

  raw = b''.join(b'\x00' + bytes(r) for r in rows)
  png = b'\x89PNG\r\n\x1a\n'
  png += chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0))
  png += chunk(b'IDAT', zlib.compress(raw, 9))
  png += chunk(b'IEND', b'')
  with open(path, 'wb') as f:
    f.write(png)


def build_texture():
  rows = []
  for py in range(TEX_H):
    row = []
    for px in range(TEX_W):
      acc = [0.0, 0.0, 0.0]
      count = 0
      for sy in range(SUPERSAMPLE):
        for sx in range(SUPERSAMPLE):
          u = (px + (sx + 0.5) / SUPERSAMPLE) / TEX_W
          # Row 0 is the front: the engine flips V by default.
          v = 1.0 - (py + (sy + 0.5) / SUPERSAMPLE) / TEX_H
          x = (u * 2.0 - 1.0) * HALF_WIDTH
          y = Y_REAR + v * (Y_FRONT - Y_REAR)
          yn = (y - Y_CENTER) / HALF_LENGTH
          w = half_width(yn)
          xn = x / w if w > 1e-6 else 2.0
          a = albedo(xn, yn)
          if a is None:
            a = TRIM  # Bleed for texture filtering; never visible.
          for k in range(3):
            acc[k] += a[k]
          count += 1
      row.extend(int(round(255 * c / count)) for c in acc)
      row.append(255)
    rows.append(row)
  return rows


def main():
  root = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
  out_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(root, 'data', 'symbols', 'default')
  verts, uvs, normals, faces = build_mesh()
  write_obj(os.path.join(out_dir, 'car.obj'), verts, uvs, normals, faces)
  sverts, sfaces = build_shadow()
  write_shadow_obj(os.path.join(out_dir, 'car_shadow.obj'), sverts, sfaces)
  write_png(os.path.join(out_dir, 'car.png'), TEX_W, TEX_H, build_texture())
  print('car.obj: %d triangles, car_shadow.obj: %d triangles' % (len(faces), len(sfaces)))


if __name__ == '__main__':
  main()
