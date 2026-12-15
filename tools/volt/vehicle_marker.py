#!/usr/bin/env python3
"""Generates the Volt "mini car" position marker for the drape Arrow3d renderer.

Outputs into data/symbols/default/ (or the folder given as the first argument):
  car.obj         textured top-view car mesh (positions, normals, planar UVs)
  car_shadow.obj  flat silhouette + soft ring; u = intensity (used for shadow, outline and halo)
  car_<color>.png one painted texture per Volt vehicle color (body, glass, white LED light bars, red
                  tail bar). The engine draws it with a white tint, so the lights keep their own colors
                  while the obsolete-position tint, keyline and halo still apply.

Coordinate system expected by Arrow3d: x right, y forward, -z towards the viewer. One unit is
kArrowSize (12 dp) before zoom scaling. The default arrow spans y in [-1.0, 2.27]; the car keeps its rear
close to -1.0 so the routing offset computed for the arrow stays valid.

Only the Python standard library is used, so the assets can be regenerated anywhere:
  python3 tools/volt/vehicle_marker.py
"""

import math
import os
import struct
import sys
import zlib

# Footprint of an electric crossover (about 4.75 m x 1.92 m, ratio 2.45).
HALF_WIDTH = 0.66
Y_REAR = -1.10
Y_FRONT = 2.13
HALF_LENGTH = (Y_FRONT - Y_REAR) / 2.0
Y_CENTER = (Y_FRONT + Y_REAR) / 2.0
END_ROUNDNESS = 4.2  # Superellipse exponent of the nose and tail: rounded corners, flat ends.

# Heights (positive = towards the viewer, written as -z).
SILL_HEIGHT = 0.12
BODY_HEIGHT = 0.40
CABIN_HEIGHT = 0.22

# Vehicle colors, same keys and values as VehicleColor in android/libs/ev (ui/VehicleAppearance.kt).
COLORS = {
  'electric_blue': 0x1E8BFF,
  'white': 0xF2F4F7,
  'black': 0x353A42,
  'gray': 0x8C95A1,
  'red': 0xE3262F,
  'green': 0x22C98A,
  'yellow': 0xFFC21A,
  'orange': 0xFF7A1A,
  'violet': 0x8B5CF6,
}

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
  # Soft wheel-arch flares and a nose a little narrower than the tail.
  flare = 0.025 * (math.exp(-((yn - 0.56) / 0.16) ** 2) + math.exp(-((yn + 0.62) / 0.16) ** 2))
  return w * (1.0 + flare) * (1.0 - 0.06 * max(0.0, yn) ** 2)


def cabin_profile(yn):
  # Short steep hatch, long roof, raked windshield.
  return smoothstep(-0.86, -0.64, yn) * (1.0 - smoothstep(0.16, 0.46, yn))


def height(xn, yn):
  ax = min(1.0, abs(xn))
  shoulder = (1.0 - ax**2.4) ** (1.0 / 2.4)
  ends = (1.0 - min(1.0, abs(yn)) ** 4) ** (1.0 / 4.0)
  body = SILL_HEIGHT + (BODY_HEIGHT - SILL_HEIGHT) * shoulder * ends
  body -= 0.07 * smoothstep(0.48, 1.0, yn)  # Short hood dips towards the nose.
  cabin_x = 1.0 - smoothstep(0.58, 0.84, ax)  # Tumblehome: the greenhouse is narrower than the body.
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


# Paint, as 0..1 RGB. The texture is drawn with a white tint, so these are the final colors before lighting.
GLASS = (0.07, 0.09, 0.12)
GLASS_EDGE = (0.16, 0.19, 0.24)
GLASS_SHEEN = (0.24, 0.29, 0.36)
TRIM = (0.10, 0.11, 0.13)
LED = (1.0, 1.0, 0.98)
LED_SOFT = (0.86, 0.92, 1.0)
TAIL = (0.86, 0.06, 0.12)
TAIL_CORE = (1.0, 0.30, 0.32)


def rgb(hex_color):
  return tuple(((hex_color >> s) & 0xFF) / 255.0 for s in (16, 8, 0))


def scale(c, k):
  return tuple(min(1.0, v * k) for v in c)


def mix(a, b, t):
  return tuple(x + (y - x) * t for x, y in zip(a, b))


def albedo(xn, yn, body):
  """Paint for normalized footprint coordinates, None outside the car."""
  if abs(yn) > 1.0 or abs(xn) > 1.0:
    return None
  ax = abs(xn)
  ay = abs(yn)
  # Dark rubbing strip along the outline: a crisp edge on any map.
  if ax > 0.965 or ay > 0.992:
    return TRIM
  # Rear light bar across the whole tail, brighter at the corners.
  if -0.975 < yn < -0.935 and ax < 0.90:
    return TAIL_CORE if ax > 0.70 else TAIL
  # Front: slanted LED headlights at the corners joined by a thin light bar.
  if 0.865 < yn < 0.95 and 0.42 + 0.9 * (0.95 - yn) < ax < 0.90:
    return LED if yn > 0.885 else LED_SOFT
  if 0.912 < yn < 0.930 and ax <= 0.52:
    return LED_SOFT
  # Mirrors with dark caps.
  if 0.34 < yn < 0.41 and ax > 0.86:
    return TRIM
  # Windshield: wide at the base, rounded upper corners, a diagonal sheen.
  if 0.15 < yn < 0.46:
    t = (yn - 0.15) / 0.31
    edge = 0.58 + 0.16 * t - 0.14 * (1.0 - t) ** 6
    if ax < edge:
      streak = xn + 0.8 * (yn - 0.15)
      if 0.30 < streak < 0.37:
        return GLASS_SHEEN
      return GLASS_EDGE if ax > edge - 0.05 else GLASS
  # Panoramic glass roof, separated from the windshield by a slim body-colored header.
  if -0.62 < yn < 0.125 and ax < 0.585:
    if ax > 0.55 or yn < -0.595 or yn > 0.10:
      return GLASS_EDGE
    return mix(GLASS, GLASS_EDGE, 0.6 * (yn + 0.62) / 0.745)
  # Rear window of the hatch.
  if -0.84 < yn < -0.655 and ax < 0.56 - 0.10 * (yn + 0.655) / -0.185:
    return GLASS
  # Side windows along the greenhouse, rounded ends, broken by the B-pillar.
  if -0.68 < yn < 0.40 and 0.64 < ax < 0.78 and not -0.17 < yn < -0.11:
    if yn > 0.30 and ax > 0.64 + (yn - 0.30) * 1.4:
      pass
    else:
      return GLASS
  # Body: baked occlusion towards the edges, hood creases, slightly brighter roof rails.
  shade = 1.0 - 0.22 * smoothstep(0.74, 0.97, ax) - 0.16 * smoothstep(0.84, 0.99, ay)
  if yn > 0.48 and 0.30 < ax < 0.34:
    shade *= 0.93
  if 0.55 < ax < 0.63 and -0.66 < yn < 0.14:
    shade *= 1.06
  return scale(body, shade)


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


def build_texture(body):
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
          a = albedo(xn, yn, body)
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
  for key, value in COLORS.items():
    write_png(os.path.join(out_dir, 'car_%s.png' % key), TEX_W, TEX_H, build_texture(rgb(value)))
  print('car.obj: %d triangles, car_shadow.obj: %d triangles, %d textures' % (len(faces), len(sfaces), len(COLORS)))


if __name__ == '__main__':
  main()
