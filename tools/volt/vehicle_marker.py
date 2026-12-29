#!/usr/bin/env python3
"""Generates the Volt "mini car" position marker for the drape Arrow3d renderer.

Outputs into data/symbols/default/ (or the folder given as the first argument):
  car.obj             a compact electric hatchback: lofted body, wheels, mirrors (positions, normals, UVs)
  car_shadow.obj      flat silhouette + soft ring; u = intensity (used for shadow, outline and halo)
  car_headlights.obj  flat light of the headlights on the road; u = intensity, drawn at night only
  car_<color>.png     one painted texture per Volt vehicle color

The alpha of the textures is the material for the car shader (libs/shaders/GL/arrow3d_textured.fsh.glsl), not the
opacity: 0 = light that shines at night, 0.5 = matte (tyres, trim), 1 = glossy (paint, glass).

Coordinate system expected by Arrow3d: x right, y forward, -z towards the viewer. One unit is
kArrowSize (12 dp) before zoom scaling, about 1.33 m of the real car. The default arrow spans y in [-1.0, 2.27]; the car
keeps its rear close to -1.0 so the routing offset computed for the arrow stays valid.

The model is original, made by the formulas below: no third-party asset and no carmaker design or logo.
Only the Python standard library is used, so the assets can be regenerated anywhere:
  python3 tools/volt/vehicle_marker.py
"""

import math
import os
import struct
import sys
import zlib

# Footprint. Heights below are positive towards the viewer and written as -z.
HALF_WIDTH = 0.66
Y_REAR = -1.10
Y_FRONT = 2.13
HALF_LENGTH = (Y_FRONT - Y_REAR) / 2.0
Y_CENTER = (Y_FRONT + Y_REAR) / 2.0

CLEARANCE = 0.12
ROOF = 1.08
AXLES = (-0.48, 1.50)
WHEEL_RADIUS = 0.265
WHEEL_WIDTH = 0.17
WHEEL_X = 0.635  # Outer face of the tyres.
ARCH_RADIUS = 0.315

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

# Grid of the body: rows from the tail to the nose, columns from the left sill over the roof to the right sill.
FACE_ROWS = 9  # On the vertical tail and nose.
BODY_ROWS = 58
SIDE_COLS = 6
WINDOW_COLS = 3
ROOF_COLS = 10  # On the whole width.
COLS = 2 * (SIDE_COLS + WINDOW_COLS) + ROOF_COLS

# Close to the size of the car on a phone: the engine has no mipmaps and a finer texture would shimmer.
TEX = 256
SUPERSAMPLE = 4
# Shares of the texture: the unrolled body takes the top, the wheel and plain materials the bottom.
BODY_V = 0.86
FACE_T = 0.15  # Shares of the rows direction for the tail and for the nose.
WHEEL_CELL = 0.13

LIGHT, MATTE, GLOSS = 0.0, 0.5, 1.0


def smoothstep(e0, e1, x):
  t = min(1.0, max(0.0, (x - e0) / (e1 - e0)))
  return t * t * (3.0 - 2.0 * t)


def lerp(a, b, t):
  return a + (b - a) * t


def curve(points, x):
  """Smooth curve through points sorted by x."""
  if x <= points[0][0]:
    return points[0][1]
  for (x0, y0), (x1, y1) in zip(points, points[1:]):
    if x <= x1:
      return lerp(y0, y1, smoothstep(x0, x1, x))
  return points[-1][1]


def half_width(y):
  """Half width of the body seen from above."""
  yn = (y - Y_CENTER) / HALF_LENGTH
  a = min(1.0, abs(yn))
  roundness, end = (3.0, 0.955) if yn > 0 else (4.0, 0.975)
  w = HALF_WIDTH * (1.0 - (a * end) ** (2 * roundness)) ** (1.0 / roundness)
  waist = 0.018 * math.exp(-(((y - 0.5) / 0.55) ** 2))  # The doors are a little narrower than the arches.
  return w - waist


def belt(y):
  """Height of the shoulder line: hood, bottom of the windows, tail."""
  return curve(((-1.10, 0.70), (-0.70, 0.72), (0.90, 0.66), (1.50, 0.63), (2.13, 0.52)), y)


def cabin(y):
  """0 on the hood and the tail, 1 under the roof."""
  front = 1.0 - min(1.0, max(0.0, (y - 0.42) / (1.26 - 0.42)))
  rear = min(1.0, max(0.0, (y + 1.09) / (1.09 - 0.80)))
  # Straight glass, short rounded ends.
  return min(1.0, 1.06 * front ** 0.92) * min(1.0, 1.04 * rear**0.8)


def roof(y):
  crown = ROOF - 0.05 * ((y - 0.05) / 0.8) ** 2 if y < 0.05 else ROOF - 0.03 * ((y - 0.05) / 0.45) ** 2
  return max(belt(y) + 0.02, lerp(belt(y) + 0.02, max(crown, 0.9), cabin(y)))


def lower_edge(y):
  z = CLEARANCE
  for axle in AXLES:
    d = abs(y - axle)
    if d < ARCH_RADIUS:
      z = max(z, WHEEL_RADIUS + math.sqrt(ARCH_RADIUS**2 - d**2))
  return z


def section(s, y):
  """Point (x, height) of the cross section. s in [-1, 1]: left sill, roof in the middle, right sill."""
  side = -1.0 if s < 0 else 1.0
  a = 1.0 - abs(s)  # 0 on the sill, 1 on the axis of the car.
  w = half_width(y)
  z_belt = belt(y)
  a_belt = 2.0 * SIDE_COLS / COLS
  a_roof = 2.0 * (SIDE_COLS + WINDOW_COLS) / COLS
  if a <= a_belt:
    t = a / a_belt
    low = lower_edge(y)
    z = lerp(low, z_belt, t)
    zn = (z - 0.40) / 0.34
    # Widest at the middle of the door, turning in at the sill and into a soft shoulder.
    x = w * (1.0 - 0.045 * max(0.0, -zn) ** 2 - 0.075 * max(0.0, zn) ** 2.5)
    return side * x, z
  c = cabin(y)
  z_roof = roof(y)
  x_belt = w * 0.925
  x_roof = lerp(x_belt * (COLS - 2 * (SIDE_COLS + WINDOW_COLS)) / (COLS - 2 * SIDE_COLS), HALF_WIDTH * 0.755, c)
  x_roof = min(x_roof, x_belt * 0.97)
  if a <= a_roof:
    t = (a - a_belt) / (a_roof - a_belt)
    hood = 0.03 * t
    z = lerp(z_belt + hood, z_roof - 0.07 * c, t) if c > 0 else z_belt + hood
    x = lerp(x_belt, x_roof, t**1.25)
    return side * x, z
  t = (a - a_roof) / (1.0 - a_roof)
  x = x_roof * (1.0 - t)
  edge = z_roof - 0.07 * c if c > 0 else z_belt + 0.03
  return side * x, edge + (0.07 * c + 0.03 * (1.0 - c)) * (1.0 - (1.0 - t) ** 2.6)


def bow(x, y):
  """The nose, and less the tail, are curved when seen from above."""
  a = (x / HALF_WIDTH) ** 2
  return y - 0.17 * a * smoothstep(1.55, 2.05, y) + 0.08 * a * (1.0 - smoothstep(-1.05, -0.75, y))


def surface(s, t):
  """Point of the body, t in [0, 1] from the bottom of the tail to the bottom of the nose."""
  x, y, z = flat_ended_surface(s, t)
  return x, bow(x, y), z


def flat_ended_surface(s, t):
  if FACE_T <= t <= 1.0 - FACE_T:
    k = (t - FACE_T) / (1.0 - 2.0 * FACE_T)
    # More rows near the ends, where the shape turns.
    k = lerp(k, (1.0 - math.cos(math.pi * k)) / 2.0, 0.35)
    y = lerp(Y_REAR + 0.05, Y_FRONT - 0.09, k)
    x, z = section(s, y)
    return x, y, -z
  # The tail and the nose: the end section goes down to the bumper and bulges a little.
  is_tail = t < FACE_T
  k = 1.0 - (t / FACE_T if is_tail else (1.0 - t) / FACE_T)
  y_end, depth = (Y_REAR + 0.05, -0.05) if is_tail else (Y_FRONT - 0.09, 0.09)
  x, z = section(s, y_end)
  low = 0.16
  z = max(low, z)
  drop = k**1.15
  z_new = lerp(z, low, drop)
  bulge = math.sin(math.pi * min(1.0, k * 1.35 + 0.02) / 2.0) ** (0.75 if is_tail else 0.9)
  bulge -= 0.35 * smoothstep(0.75, 1.0, k)
  return x * (1.0 - 0.03 * k), y_end + depth * bulge, -z_new


def normalize(v):
  n = math.sqrt(v[0] ** 2 + v[1] ** 2 + v[2] ** 2)
  return (v[0] / n, v[1] / n, v[2] / n) if n > 1e-9 else (0.0, 0.0, -1.0)


def cross(a, b):
  return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def surface_normal(s, t):
  es, et = 0.012, 0.004
  s0, s1 = max(-1.0, s - es), min(1.0, s + es)
  t0, t1 = max(0.0, t - et), min(1.0, t + et)
  ds = tuple(b - a for a, b in zip(surface(s0, t), surface(s1, t)))
  dt = tuple(b - a for a, b in zip(surface(s, t0), surface(s, t1)))
  # s goes to the right and t to the front, so this one leaves the car.
  return normalize(cross(dt, ds))


def body_uv(s, t):
  return (s + 1.0) / 2.0, 1.0 - BODY_V * (1.0 - t)


class Mesh:
  def __init__(self):
    self.verts, self.uvs, self.normals, self.faces = [], [], [], []

  def add(self, p, n, uv):
    self.verts.append(p)
    self.normals.append(n)
    self.uvs.append(uv)
    return len(self.verts)

  def quad(self, a, b, c, d):
    self.faces.append((a, b, c))
    self.faces.append((a, c, d))


# Centers of the plain materials in the bottom part of the texture.
def cell_uv(index, x=0.0, y=0.0):
  """x, y in [-1, 1] inside of the cell."""
  half = WHEEL_CELL / 2.0
  return WHEEL_CELL * index + half + x * half * 0.94, half + y * half * 0.94


CELL_WHEEL, CELL_TYRE, CELL_BLACK, CELL_BODY, CELL_GLASS = range(5)


def add_body(mesh):
  ts = [FACE_T * i / FACE_ROWS for i in range(FACE_ROWS)]
  ts += [FACE_T + (1.0 - 2.0 * FACE_T) * i / BODY_ROWS for i in range(BODY_ROWS)]
  ts += [1.0 - FACE_T + FACE_T * i / FACE_ROWS for i in range(FACE_ROWS + 1)]
  grid = []
  for t in ts:
    row = []
    for j in range(COLS + 1):
      s = -1.0 + 2.0 * j / COLS
      row.append(mesh.add(surface(s, t), surface_normal(s, t), body_uv(s, t)))
    grid.append(row)
  for r0, r1 in zip(grid, grid[1:]):
    for j in range(COLS):
      mesh.quad(r0[j], r1[j], r1[j + 1], r0[j + 1])


def add_box(mesh, x0, x1, y0, y1, z0, z1, cell):
  uv = cell_uv(cell)
  corners = [(x, y, -z) for x in (x0, x1) for y in (y0, y1) for z in (z0, z1)]
  sides = (
    ((0, 1, 3, 2), (-1.0, 0.0, 0.0)),
    ((4, 6, 7, 5), (1.0, 0.0, 0.0)),
    ((0, 4, 5, 1), (0.0, -1.0, 0.0)),
    ((2, 3, 7, 6), (0.0, 1.0, 0.0)),
    ((1, 5, 7, 3), (0.0, 0.0, -1.0)),
  )
  for indices, n in sides:
    mesh.quad(*(mesh.add(corners[i], n, uv) for i in indices))


def add_wheel(mesh, side, axle, segments=22):
  x_out, x_in = side * WHEEL_X, side * (WHEEL_X - WHEEL_WIDTH)
  r, r_face = WHEEL_RADIUS, WHEEL_RADIUS * 0.90
  tyre = cell_uv(CELL_TYRE)
  center = mesh.add((x_out - side * 0.02, axle, -r), (side, 0.0, 0.0), cell_uv(CELL_WHEEL))
  rings = []
  for k in range(segments + 1):
    a = 2.0 * math.pi * k / segments
    c, h = math.cos(a), math.sin(a)
    face = mesh.add((x_out, axle + r_face * c, -(r + r_face * h)), (side, 0.0, 0.0), cell_uv(CELL_WHEEL, c, h))
    n = normalize((side * 0.35, c, -h))
    outer = mesh.add((x_out - side * 0.025, axle + r * c, -(r + r * h)), n, tyre)
    inner = mesh.add((x_in, axle + r * c, -(r + r * h)), (0.0, c, -h), tyre)
    rings.append((face, outer, inner))
  for (f0, o0, i0), (f1, o1, i1) in zip(rings, rings[1:]):
    mesh.faces.append((center, f0, f1))
    mesh.quad(f0, o0, o1, f1)
    mesh.quad(o0, i0, i1, o1)


def add_mirror(mesh, side, rings=4, segments=8):
  cx, cy, cz = side * 0.63, 0.90, 0.735
  rx, ry, rz = 0.08, 0.045, 0.05
  grid = []
  for i in range(rings + 1):
    lat = math.pi * i / rings - math.pi / 2.0
    row = []
    for k in range(segments + 1):
      lon = 2.0 * math.pi * k / segments
      d = (math.cos(lat) * math.cos(lon), math.sin(lat), math.cos(lat) * math.sin(lon))
      cell = CELL_BLACK if d[1] < -0.8 else CELL_BODY
      row.append(mesh.add((cx + rx * d[0], cy + ry * d[1], -(cz + rz * d[2])),
                          normalize((d[0] / rx, d[1] / ry, -d[2] / rz)), cell_uv(cell)))
    grid.append(row)
  for r0, r1 in zip(grid, grid[1:]):
    for k in range(segments):
      mesh.quad(r0[k], r0[k + 1], r1[k + 1], r1[k])


def build_mesh():
  mesh = Mesh()
  add_body(mesh)
  # Dark inside behind the wheels and under the body.
  add_box(mesh, -0.44, 0.44, Y_REAR + 0.12, Y_FRONT - 0.16, 0.10, 0.50, CELL_BLACK)
  for axle in AXLES:
    for side in (-1.0, 1.0):
      add_wheel(mesh, side, axle)
  for side in (-1.0, 1.0):
    add_mirror(mesh, side)
  return mesh


def outline(segments=64):
  """Silhouette of the car on the ground, counterclockwise from the right side."""
  half = segments // 2
  ys = [Y_CENTER - math.cos(math.pi * i / half) * HALF_LENGTH for i in range(half + 1)]
  right = [(half_width(y) * (0.35 if i in (0, half) else 1.0), y) for i, y in enumerate(ys)]
  return right + [(-x, y) for x, y in reversed(right)]


def build_shadow():
  inner = outline()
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


def build_headlights(rows=12, cols=12):
  """The light on the road ahead: the intensity fades with the distance and to the sides."""
  verts, uvs, faces = [], [], []
  for i in range(rows + 1):
    t = i / rows
    y = Y_FRONT - 0.25 + 4.2 * t
    w = 0.60 + 1.35 * t
    for j in range(cols + 1):
      a = -1.0 + 2.0 * j / cols
      # Two lamps close to the car, one light further.
      lamps = math.exp(-(((abs(a) - 0.55 * (1.0 - t)) / 0.42) ** 2))
      fade = smoothstep(0.0, 0.10, t) * (1.0 - t) ** 1.6
      verts.append((a * w, y, 0.0))
      uvs.append((max(0.0, lamps * (1.0 - a**4) * fade), 0.0))
  for i in range(rows):
    for j in range(cols):
      a = i * (cols + 1) + j + 1
      b, c, d = a + 1, a + cols + 2, a + cols + 1
      faces.append(((a, a), (c, c), (b, b)))
      faces.append(((a, a), (d, d), (c, c)))
  return verts, uvs, faces


HEADER = '# Volt mini car%s, generated by tools/volt/vehicle_marker.py\n'


def write_obj(path, mesh):
  with open(path, 'w') as f:
    f.write(HEADER % '')
    for v in mesh.verts:
      f.write('v %.4f %.4f %.4f\n' % v)
    for t in mesh.uvs:
      f.write('vt %.4f %.4f\n' % t)
    for n in mesh.normals:
      f.write('vn %.3f %.3f %.3f\n' % n)
    for a, b, c in mesh.faces:
      f.write('f %d/%d/%d %d/%d/%d %d/%d/%d\n' % (a, a, a, b, b, b, c, c, c))


def write_flat_obj(path, name, verts, uvs, faces):
  with open(path, 'w') as f:
    f.write(HEADER % name)
    for v in verts:
      f.write('v %.4f %.4f %.4f\n' % v)
    for t in uvs:
      f.write('vt %.3f %.3f\n' % t)
    for face in faces:
      f.write('f ' + ' '.join('%d/%d' % fv for fv in face) + '\n')


# Paint: (share of the vehicle color, own RGB, material).
def paint(share, color, material):
  return share, color, material


GLASS = paint(0.0, (0.045, 0.055, 0.075), GLOSS)
PILLAR = paint(0.0, (0.03, 0.035, 0.045), GLOSS)
TRIM = paint(0.0, (0.085, 0.09, 0.10), MATTE)
GAP = paint(0.35, (0.0, 0.0, 0.0), 0.8)
LED = paint(0.0, (1.0, 1.0, 0.97), LIGHT)
TAIL = paint(0.0, (0.90, 0.05, 0.09), LIGHT)
TAIL_CORE = paint(0.0, (1.0, 0.20, 0.20), LIGHT)
LAMP_HOUSING = paint(0.0, (0.16, 0.02, 0.03), GLOSS)
PLATE = paint(0.0, (0.90, 0.91, 0.90), MATTE)


def body_paint(share):
  return paint(share, (0.0, 0.0, 0.0), GLOSS)


def albedo(s, t):
  """Paint of a point of the unrolled body."""
  x, y, z = surface(s, t)
  z = -z
  ax = abs(x)
  a = 1.0 - abs(s)
  a_belt = 2.0 * SIDE_COLS / COLS
  a_roof = 2.0 * (SIDE_COLS + WINDOW_COLS) / COLS
  if t < FACE_T:
    # Tail (the lamps are larger than real ones, to be seen at the size of the marker): light across the hatch, brighter hooks at the corners, plate, dark bumper.
    if z < 0.27 + 0.03 * smoothstep(0.35, 0.6, ax):
      return TRIM
    if 0.525 < z < 0.655:
      if 0.575 < z < 0.615 or ax > 0.36 and 0.54 < z < 0.64:
        return TAIL_CORE if ax > 0.36 else TAIL
      return LAMP_HOUSING
    if 0.375 < z < 0.475 and ax < 0.19:
      return PLATE
    if (0.37 < z < 0.49) and ax < 0.21:
      return TRIM
    if 0.325 < z < 0.337:
      return GAP
    return body_paint(0.80 + 0.2 * smoothstep(0.27, 0.6, z))
  if t > 1.0 - FACE_T:
    # Nose: thin lamps, closed grille of an electric car, dark air intake.
    if z < 0.31 and ax < 0.46:
      return TRIM
    if 0.445 < z < 0.49 and ax > 0.27:
      return LED
    if 0.462 < z < 0.474:
      return LED
    return body_paint(0.80 + 0.2 * smoothstep(0.2, 0.5, z))
  if a <= a_belt:
    # Sides: lights that turn around the corners, sills, arches, doors.
    if y < Y_REAR + 0.21 and 0.54 < z < 0.64:
      return TAIL_CORE
    if y > Y_FRONT - 0.40 and 0.455 < z < 0.495:
      return LED
    if z < 0.175 or z < lower_edge(y) + 0.032:
      return TRIM
    if 0.22 < z and (abs(y - 1.03) < 0.008 or abs(y - 0.28) < 0.008 or abs(y + 0.42) < 0.008 and z > 0.6):
      return GAP
    if abs(z - 0.605) < 0.012 and (0.33 < y < 0.45 or -0.36 < y < -0.24):
      return PILLAR
    return body_paint(0.74 + 0.26 * smoothstep(0.15, 0.55, z))
  c = cabin(y)
  if a <= a_roof:
    # Side windows with black pillars; the hood and the tail have none.
    h = (a - a_belt) / (a_roof - a_belt)
    if y > 1.26:
      return GAP if h > 0.93 and y < 2.0 else body_paint(1.0)
    if c < 0.30 or not 0.10 < h < 0.90:
      return PILLAR if 0.10 < h < 0.90 and c > 0.12 else body_paint(0.97)
    if abs(y - 0.28) < 0.03 or y < -0.62:
      return PILLAR
    return GLASS
  # From above: windshield, painted roof with a sunroof, rear window. A black roof hides the vehicle color.
  h = (a - a_roof) / (1.0 - a_roof)
  if y > 1.30:
    return body_paint(1.0)
  if y > 1.22:
    return TRIM
  if y > 0.47:
    return PILLAR if h < 0.07 else GLASS
  if y > -0.80:
    if 0.02 < y < 0.33 and h > 0.30:
      return GLASS
    return body_paint(1.0)
  if y > -1.0:
    return body_paint(0.9) if h < 0.12 or y > -0.835 else GLASS
  return body_paint(0.95)


def cell_paint(index, x, y):
  r = math.hypot(x, y)
  if index == CELL_WHEEL:
    if r > 0.80:
      return paint(0.0, (0.055, 0.058, 0.065), MATTE)
    if r > 0.72:
      return paint(0.0, (0.62, 0.65, 0.69), GLOSS)
    if r < 0.16:
      return paint(0.0, (0.30, 0.32, 0.35), GLOSS)
    # Five double spokes.
    a = math.atan2(y, x) / (2.0 * math.pi) * 5.0
    d = abs(a - round(a)) / 5.0 * 2.0 * math.pi * r
    return paint(0.0, (0.60, 0.63, 0.67), GLOSS) if 0.03 < d < 0.16 else paint(0.0, (0.07, 0.075, 0.085), MATTE)
  if index == CELL_TYRE:
    return paint(0.0, (0.055, 0.058, 0.065), MATTE)
  if index == CELL_BODY:
    return body_paint(0.95)
  if index == CELL_GLASS:
    return GLASS
  return paint(0.0, (0.02, 0.022, 0.026), MATTE)


def rgb(hex_color):
  return tuple(((hex_color >> s) & 0xFF) / 255.0 for s in (16, 8, 0))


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


def build_layers():
  """Average paint of each pixel, the same for all the colors."""
  rows = []
  for py in range(TEX):
    row = []
    for px in range(TEX):
      acc = [0.0] * 5
      for sy in range(SUPERSAMPLE):
        for sx in range(SUPERSAMPLE):
          u = (px + (sx + 0.5) / SUPERSAMPLE) / TEX
          # Row 0 is the nose: the engine flips V by default.
          v = 1.0 - (py + (sy + 0.5) / SUPERSAMPLE) / TEX
          if v >= 1.0 - BODY_V:
            share, color, material = albedo(u * 2.0 - 1.0, 1.0 - (1.0 - v) / BODY_V)
          else:
            index = int(u / WHEEL_CELL)
            half = WHEEL_CELL / 2.0
            x = (u - WHEEL_CELL * index - half) / (half * 0.94)
            y = (v - half) / (half * 0.94)
            share, color, material = cell_paint(index, x, y)
          for k, value in enumerate((share, *color, material)):
            acc[k] += value
      row.append(tuple(value / SUPERSAMPLE**2 for value in acc))
    rows.append(row)
  return rows


def build_texture(layers, body):
  rows = []
  for layer in layers:
    row = []
    for share, r, g, b, material in layer:
      for own, value in zip((r, g, b), body):
        row.append(int(round(255 * min(1.0, own + share * value))))
      row.append(int(round(255 * material)))
    rows.append(row)
  return rows


def write_meshes(out_dir, mesh):
  write_obj(os.path.join(out_dir, 'car.obj'), mesh)
  verts, faces = build_shadow()
  write_flat_obj(os.path.join(out_dir, 'car_shadow.obj'), ' silhouette', verts, [(0.0, 0.0), (1.0, 1.0)], faces)
  write_flat_obj(os.path.join(out_dir, 'car_headlights.obj'), ' headlights', *build_headlights())


def main():
  root = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
  out_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(root, 'data', 'symbols', 'default')
  mesh = build_mesh()
  write_meshes(out_dir, mesh)
  layers = build_layers()
  for key, value in COLORS.items():
    write_png(os.path.join(out_dir, 'car_%s.png' % key), TEX, TEX, build_texture(layers, rgb(value)))
  print('car.obj: %d triangles, %d textures' % (len(mesh.faces), len(COLORS)))


if __name__ == '__main__':
  main()
