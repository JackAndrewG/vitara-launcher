"""Low-poly Vitara 3 puertas (1a generación) dibujado por código.

Genera PNG transparentes del carro visto desde distintos ángulos:
  python3 tools/render_vitara.py <carpeta_salida> [--sheet]
Ángulo 0 = vista trasera; positivo = la cámara gira hacia el lado derecho del carro.
"""
import math, os, sys
from PIL import Image, ImageDraw, ImageFilter

# ---------- colores
WHITE = (236, 238, 240)
GLASS = (34, 40, 48)
TRIM = (52, 54, 58)
TIRE = (24, 24, 26)
RIM = (178, 182, 188)
HUB = (90, 94, 100)
RED = (200, 30, 36)
AMBER = (235, 140, 30)
LIGHT = (240, 240, 220)
PLATE = (30, 30, 32)

def norm(v):
    l = math.sqrt(sum(c * c for c in v)) or 1
    return tuple(c / l for c in v)

def sub(a, b): return (a[0] - b[0], a[1] - b[1], a[2] - b[2])
def cross(a, b): return (a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])
def dot(a, b): return a[0]*b[0] + a[1]*b[1] + a[2]*b[2]

faces = []  # (points, color, shade, bias)
markers = []  # (tag, points): luces que el launcher ilumina encima

def part(polys, color, shade=True, center=None):
    pts = [p for poly in polys for p in poly]
    c = center or tuple(sum(p[i] for p in pts) / len(pts) for i in range(3))
    for poly in polys:
        n = norm(cross(sub(poly[1], poly[0]), sub(poly[2], poly[0])))
        fc = tuple(sum(p[i] for p in poly) / len(poly) for i in range(3))
        if dot(n, sub(fc, c)) < 0:
            poly = poly[::-1]
        faces.append((poly, color, shade, 0.0))

def prism(section, z0, z1, color, caps=True):
    """Extrude a convex polygon in the XY plane along Z."""
    a = [(x, y, z0) for x, y in section]
    b = [(x, y, z1) for x, y in section]
    polys = [[a[i], a[(i+1) % len(a)], b[(i+1) % len(b)], b[i]] for i in range(len(a))]
    if caps:
        polys += [a, b]
    part(polys, color)

def loft(rings, color):
    """Faces between rings of equal size (convex solid)."""
    polys = []
    for r0, r1 in zip(rings, rings[1:]):
        n = len(r0)
        polys += [[r0[i], r0[(i+1) % n], r1[(i+1) % n], r1[i]] for i in range(n)]
    polys += [rings[0], rings[-1]]
    part(polys, color)

def box(x0, x1, y0, y1, z0, z1, color):
    prism([(x0, y0), (x1, y0), (x1, y1), (x0, y1)], z0, z1, color)

def quad(p, color, shade=True, out=None, bias=0.0, tag=None):
    """Flat decal; `out` = outward direction used to fix the winding."""
    if out is not None:
        n = cross(sub(p[1], p[0]), sub(p[2], p[0]))
        if dot(n, out) < 0:
            p = p[::-1]
    faces.append((p, color, shade, bias))
    if tag:
        markers.append((tag, p))

def cylinder(cx, cy, cz, r, axis, w, color, seg=20, rim_color=None, rim_r=None, hub_r=None, bias=0.0):
    ring0, ring1 = [], []
    for i in range(seg):
        t = 2 * math.pi * i / seg
        u, v = r * math.cos(t), r * math.sin(t)
        if axis == 'x':
            ring0.append((cx - w/2, cy + v, cz + u)); ring1.append((cx + w/2, cy + v, cz + u))
        else:
            ring0.append((cx + u, cy + v, cz - w/2)); ring1.append((cx + u, cy + v, cz + w/2))
    n0 = len(faces)
    loft([ring0, ring1], color)
    for i in range(n0, len(faces)):
        f = faces[i]
        faces[i] = (f[0], f[1], f[2], bias)
    if rim_color:
        for side, ring in ((-1, ring0), (1, ring1)):
            for rr, col in ((rim_r, rim_color), (hub_r, HUB)):
                pts = []
                for i in range(seg):
                    t = 2 * math.pi * i / seg
                    u, v = rr * math.cos(t), rr * math.sin(t)
                    off = side * (w/2 + 0.004 * (2 if col == HUB else 1))
                    pts.append((cx + off, cy + v, cz + u) if axis == 'x' else (cx + u, cy + v, cz + off))
                o = (side, 0, 0) if axis == 'x' else (0, 0, side)
                quad(pts, col, out=o, bias=bias + (0.5 if col == RIM else 0.6))

# ---------- modelo (metros; x derecha, y arriba, z hacia el frente)
W = 0.82          # media anchura carrocería
ZR, ZF = -1.62, 1.72
# carrocería baja (planta con esquinas recortadas)
sec = [(-W, 0.42), (W, 0.42), (W, 1.02), (-W, 1.02)]
c = 0.07
rings = []
for z, w, ytop in ((ZR, W - c, 1.02), (ZR + c, W, 1.03), (ZF - 0.12, W, 0.98), (ZF, W - 0.06, 0.92)):
    rings.append([(-w, 0.42, z), (w, 0.42, z), (w, ytop, z), (-w, ytop, z)])
loft(rings, WHITE)
# costados con los pasos de rueda recortados: el lado largo del loft se reemplaza
# por franjas angostas para que el orden de dibujo funcione contra las ruedas
WELLS = (-1.05, 1.12)
RW, YC = 0.44, 0.40          # radio del hueco y altura de su centro
def arch_y(z):
    for zc in WELLS:
        d = z - zc
        if abs(d) < RW:
            return YC + math.sqrt(RW * RW - d * d)
    return 0.42
za, zb_ = ZR + c, ZF - 0.12
def side_top(z):
    return 1.03 + (0.98 - 1.03) * (z - za) / (zb_ - za)
faces[:] = [f for f in faces if not ((all(abs(p[0] - W) < 1e-6 for p in f[0]) or all(abs(p[0] + W) < 1e-6 for p in f[0])) and
                                     min(p[2] for p in f[0]) <= za + 1e-6 and max(p[2] for p in f[0]) >= zb_ - 1e-6)]
N = 60
zs = [za + (zb_ - za) * i / N for i in range(N + 1)]
for zc in WELLS:  # cortes siguiendo el arco (por ángulo) para que el borde sea curvo
    zs += [zc + RW * math.cos(math.pi * i / 32) for i in range(33)]
zs = sorted(set(round(z, 5) for z in zs))
for sd in (-1, 1):
    for z0, z1 in zip(zs, zs[1:]):
        q = [(sd * W, arch_y(z0), z0), (sd * W, arch_y(z1), z1), (sd * W, side_top(z1), z1), (sd * W, side_top(z0), z0)]
        quad(q, WHITE, out=(sd, 0, 0))
    # interior del paso de rueda (techo curvo y pared interna oscuros) y moldura
    LINER = (14, 14, 16)
    for zc in WELLS:
        n = 16
        angs = [math.pi * i / n for i in range(n + 1)]
        pt = lambda a, r: (zc + r * math.cos(a), YC + r * math.sin(a))
        for a0, a1 in zip(angs, angs[1:]):
            (z0, y0), (z1, y1) = pt(a0, RW), pt(a1, RW)
            for sg in (1, -1):  # doble cara: siempre tapa lo que hay detrás
                quad([(sd * W, y0, z0), (sd * (W - 0.32), y0, z0), (sd * (W - 0.32), y1, z1), (sd * W, y1, z1)],
                     LINER, False, out=(0, sg * (-(y0 + y1) / 2 + YC), sg * (-(z0 + z1) / 2 + zc)), bias=0.04)
            quad([(sd * (W - 0.32), YC, zc), (sd * (W - 0.32), y0, z0), (sd * (W - 0.32), y1, z1)], LINER, False, out=(sd, 0, 0))
            (i0, iy0), (i1, iy1) = pt(a0, RW - 0.01), pt(a1, RW - 0.01)
            (o0, oy0), (o1, oy1) = pt(a0, RW + 0.07), pt(a1, RW + 0.07)
            quad([(sd * (W + 0.01), iy0, i0), (sd * (W + 0.01), oy0, o0), (sd * (W + 0.01), oy1, o1), (sd * (W + 0.01), iy1, i1)],
                 TRIM, True, out=(sd, 0, 0), bias=0.15)
# moldura inferior y estribos
box(-W - 0.04, W + 0.04, 0.30, 0.52, ZR - 0.12, ZR + 0.25, (30, 31, 34))    # parachoques trasero
box(-W - 0.02, W + 0.02, 0.36, 0.52, ZF - 0.20, ZF + 0.10, TRIM)    # parachoques delantero
for s in (-1, 1):
    box(s * W - 0.03 if s > 0 else -W - 0.03, s * W + 0.03 if s > 0 else -W + 0.03, 0.40, 0.50, -1.05 + 0.50, 1.12 - 0.50, TRIM)  # estribo solo entre ruedas
# habitáculo blanco; los vidrios van encima como paneles oscuros
gz_r, gz_f_bot, gz_f_top = ZR + 0.02, 0.62, 0.05
cab = [
    [(-W + 0.02, 1.02, gz_r), (W - 0.02, 1.02, gz_r), (W - 0.02, 1.02, gz_f_bot), (-W + 0.02, 1.02, gz_f_bot)],
    [(-W + 0.08, 1.58, gz_r + 0.04), (W - 0.08, 1.58, gz_r + 0.04), (W - 0.08, 1.58, gz_f_top), (-W + 0.08, 1.58, gz_f_top)],
]
loft(cab, WHITE)
# techo
box(-W + 0.06, W - 0.06, 1.58, 1.64, gz_r + 0.02, gz_f_top + 0.02, WHITE)
# parrilla de techo (canasta de tubos negros)
RACK = (58, 60, 64)
rx, rz0, rz1, t = W - 0.10, gz_r + 0.06, gz_f_top - 0.02, 0.022
yb, yt = 1.70, 1.80                      # base y borde superior de la canasta
for sx in (-1, 1):
    box(sx * rx - t, sx * rx + t, yt - 2 * t, yt, rz0, rz1, RACK)          # borde superior
    box(sx * rx - t, sx * rx + t, yb, yb + 2 * t, rz0, rz1, RACK)          # base
    for i in range(7):                                                     # postes
        zz = rz0 + i * (rz1 - rz0) / 6
        box(sx * rx - t, sx * rx + t, 1.63 if i in (0, 3, 6) else yb, yt, zz - t, zz + t, RACK)
for zz, y0 in ((rz0, yb), (rz1, yb)):                                       # marco trasero y delantero
    box(-rx, rx, yt - 2 * t, yt, zz - t, zz + t, RACK)
    box(-rx, rx, y0, y0 + 2 * t, zz - t, zz + t, RACK)
    for i in range(1, 6):
        xx = -rx + i * 2 * rx / 6
        box(xx - t, xx + t, yb, yt, zz - t, zz + t, RACK)
for i in range(1, 4):                                                       # piso de la canasta
    zz = rz0 + i * (rz1 - rz0) / 4
    box(-rx, rx, yb, yb + 2 * t, zz - t, zz + t, RACK)
# ventanas
def side_pt(sd, y, z):
    """Punto sobre el costado inclinado del habitáculo, un poco hacia afuera."""
    return (sd * (W - 0.02 - (y - 1.02) / 0.56 * 0.06 + 0.006), y, z)
yb_w, yt_w = 1.09, 1.52
def a_pillar_z(y):  # borde delantero de la puerta, paralelo al parabrisas
    return gz_f_bot - 0.10 - (y - 1.02) / 0.56 * (gz_f_bot - gz_f_top)
for sd in (-1, 1):
    # vidrio de la puerta (con la esquina delantera inclinada)
    door = [(yb_w, -0.47), (yb_w, a_pillar_z(yb_w)), (yt_w, a_pillar_z(yt_w)), (yt_w, -0.47)]
    quad([side_pt(sd, y, z) for y, z in door], GLASS, False, out=(sd, 0.1, 0), bias=0.6)
    # ventana trasera lateral (cuarto)
    quarter = [(yb_w, gz_r + 0.20), (yb_w, -0.63), (yt_w, -0.63), (yt_w, gz_r + 0.24)]
    quad([side_pt(sd, y, z) for y, z in quarter], GLASS, False, out=(sd, 0.1, 0), bias=0.6)
    # reflejo suave en la puerta
    refl = [(yb_w + 0.04, -0.20), (yb_w + 0.04, -0.08), (yt_w - 0.04, 0.02), (yt_w - 0.04, -0.10)]
    quad([side_pt(sd * 1.0005, y, z) for y, z in refl], (52, 60, 72), False, out=(sd, 0.1, 0), bias=0.65)
# parabrisas
def ws(f, x):
    return (x, 1.02 + 0.56 * f + 0.004, gz_f_bot - (gz_f_bot - gz_f_top) * f + 0.004)
hw = lambda f: W - 0.02 - 0.06 * f - 0.08
quad([ws(0.07, -hw(0.07)), ws(0.07, hw(0.07)), ws(0.93, hw(0.93)), ws(0.93, -hw(0.93))], GLASS, False, out=(0, 0.7, 0.7), bias=0.6)
# vidrio trasero (en el portón)
zb = gz_r - 0.006
quad([(-W + 0.14, 1.12, zb), (W - 0.14, 1.12, zb), (W - 0.14, 1.50, zb + 0.03), (-W + 0.14, 1.50, zb + 0.03)], GLASS, False, out=(0, 0, -1), bias=0.3)
# luces traseras verticales (rojo + ámbar) con marco rojo oscuro, en las esquinas
zl = ZR - 0.006
for s in (-1, 1):
    xa, xb = s * (W - 0.18), s * (W - 0.07)
    quad([(xa - s * 0.012, 0.565, zl), (xb + s * 0.012, 0.565, zl), (xb + s * 0.012, 0.995, zl), (xa - s * 0.012, 0.995, zl)], (120, 20, 26), False, out=(0, 0, -1), bias=0.75)
    quad([(xa, 0.58, zl), (xb, 0.58, zl), (xb, 0.86, zl), (xa, 0.86, zl)], RED, False, out=(0, 0, -1), bias=0.8, tag=('red', s))
    quad([(xa, 0.875, zl), (xb, 0.875, zl), (xb, 0.98, zl), (xa, 0.98, zl)], AMBER, False, out=(0, 0, -1), bias=0.8, tag=('amber', s))

def flat(points2d, z, color, bias):
    """Polígono plano sobre la cara trasera (x, y)."""
    quad([(x, y, z) for x, y in points2d], color, False, out=(0, 0, -1), bias=bias)

def disc(cx, cy, z, r, color, bias, seg=16):
    flat([(cx + r * math.cos(2 * math.pi * i / seg), cy + r * math.sin(2 * math.pi * i / seg)) for i in range(seg)], z, color, bias)

# reflejo en el vidrio trasero
zg = gz_r - 0.009
flat([(-0.70, 1.14), (-0.50, 1.14), (-0.30, 1.48), (-0.50, 1.48)], zg, (58, 66, 80), 0.35)
# manija del portón
flat([(-0.52, 0.90), (-0.06, 0.90), (-0.06, 0.95), (-0.52, 0.95)], zl, (30, 31, 34), 0.4)
# placa negra con la S cromada
flat([(-0.52, 0.60), (-0.10, 0.60), (-0.10, 0.84), (-0.52, 0.84)], zl, (26, 27, 30), 0.4)
def S(u, v):  # u, v en 0..1 dentro del emblema
    return (-0.385 + u * 0.15, 0.625 + v * 0.19)
CHROME, CHROME_D = (226, 229, 234), (150, 154, 162)
flat([S(0.15, 1.0), S(1.0, 1.0), S(0.55, 0.62), S(0.0, 0.62)], zl - 0.002, CHROME, 0.45)   # trazo superior
flat([S(0.0, 0.62), S(0.55, 0.62), S(1.0, 0.38), S(0.45, 0.38)], zl - 0.002, CHROME_D, 0.45)  # centro
flat([S(0.45, 0.38), S(1.0, 0.38), S(0.85, 0.0), S(0.0, 0.0)], zl - 0.002, CHROME, 0.45)      # trazo inferior
# remolque bajo el parachoques
box(-0.06, 0.06, 0.30, 0.36, ZR - 0.16, ZR - 0.04, RIM)
# llanta de repuesto (a la derecha, montando sobre el vidrio), rin blanco con 6 pernos
SX, SY, SZ, SR, SW = 0.25, 0.98, ZR - 0.14, 0.35, 0.22
cylinder(SX, SY, SZ, SR, 'z', SW, TIRE, 28)
zf_ = SZ - SW / 2 - 0.004
disc(SX, SY, zf_, SR * 0.86, (40, 41, 44), 0.55, 28)    # anillo del flanco
disc(SX, SY, zf_ - 0.002, SR * 0.80, TIRE, 0.56, 28)
disc(SX, SY, zf_ - 0.004, SR * 0.60, (232, 234, 238), 0.6, 24)  # rin
disc(SX, SY, zf_ - 0.006, SR * 0.15, (28, 28, 30), 0.7, 12)     # centro
for i in range(6):
    t = 2 * math.pi * i / 6 + math.pi / 6
    disc(SX + SR * 0.38 * math.cos(t), SY + SR * 0.38 * math.sin(t), zf_ - 0.006, SR * 0.07, (150, 154, 160), 0.7, 10)
# frente: faros y parrilla
zf = ZF + 0.006
quad([(-0.40, 0.62, zf), (0.40, 0.62, zf), (0.40, 0.84, zf), (-0.40, 0.84, zf)], TRIM, False, out=(0, 0, 1), bias=0.3)
for s in (-1, 1):
    xa, xb = s * 0.44, s * (W - 0.10)
    quad([(xa, 0.64, zf), (xb, 0.64, zf), (xb, 0.84, zf), (xa, 0.84, zf)], LIGHT, False, out=(0, 0, 1), bias=0.3)
# espejos
for s in (-1, 1):
    box(s * W + (0 if s > 0 else -0.14), s * W + (0.14 if s > 0 else 0), 1.04, 1.18, 0.45, 0.55, TRIM)
# ruedas
for s in (-1, 1):
    for zc in (-1.05, 1.12):
        cylinder(s * 0.72, 0.34, zc, 0.34, 'x', 0.24, TIRE, 22, RIM, 0.20, 0.06)

# ---------- render
def render(yaw_deg, size=(600, 480), ss=3, pitch=15, dist=7.2, fov=28, target_y=0.85):
    Wd, Ht = size[0] * ss, size[1] * ss
    yaw = math.radians(yaw_deg)
    pitch_r = math.radians(pitch)
    # cámara detrás del carro (z negativo) girando alrededor del eje y
    cam = (dist * math.cos(pitch_r) * math.sin(yaw), target_y + dist * math.sin(pitch_r),
           -dist * math.cos(pitch_r) * math.cos(yaw))
    tgt = (0, target_y, 0)
    fwd = norm(sub(tgt, cam))
    right = norm(cross(fwd, (0, 1, 0)))
    right = (-right[0], -right[1], -right[2])
    up = cross(right, fwd)
    up = (-up[0], -up[1], -up[2])
    f = (Ht / 2) / math.tan(math.radians(fov / 2))
    light = norm((0.5, 0.9, -0.6))

    def proj(p):
        d = sub(p, cam)
        x, y, z = dot(d, right), dot(d, up), dot(d, fwd)
        return (Wd / 2 + f * x / z, Ht * 0.56 - f * y / z, z)

    img = Image.new('RGBA', (Wd, Ht), (0, 0, 0, 0))
    dr = ImageDraw.Draw(img)
    # sombra
    sh = Image.new('L', (Wd, Ht), 0)
    sd = ImageDraw.Draw(sh)
    ground = []
    for i in range(32):
        t = 2 * math.pi * i / 32
        ground.append(proj((1.05 * math.cos(t), 0.0, 2.0 * math.sin(t)))[:2])
    sd.polygon(ground, fill=150)
    sh = sh.filter(ImageFilter.GaussianBlur(18 * ss))
    img.paste((0, 0, 0, 255), (0, 0), sh)
    dr = ImageDraw.Draw(img)

    items = []
    for poly, color, shade, bias in faces:
        n = norm(cross(sub(poly[1], poly[0]), sub(poly[2], poly[0])))
        fc = tuple(sum(p[i] for p in poly) / len(poly) for i in range(3))
        if dot(n, sub(cam, fc)) <= 0:
            continue
        depth = math.sqrt(sum(c * c for c in sub(fc, cam)))
        k = 1.0
        if shade:
            k = 0.62 + 0.38 * max(0, dot(n, light))
        col = tuple(min(255, int(c * k)) for c in color) + (255,)
        items.append((depth - bias, [proj(p)[:2] for p in poly], col))
    items.sort(key=lambda t: -t[0])
    for _, pts, col in items:
        dr.polygon(pts, fill=col)
    marks = []
    for (kind, side), poly in markers:
        n = norm(cross(sub(poly[1], poly[0]), sub(poly[2], poly[0])))
        fc = tuple(sum(p[i] for p in poly) / len(poly) for i in range(3))
        facing = dot(norm(sub(cam, fc)), n)
        pts = [proj(p) for p in poly]
        xs, ys = [q[0] / ss for q in pts], [q[1] / ss for q in pts]
        marks.append({'kind': kind, 'side': side, 'x': round(sum(xs) / 4, 1), 'y': round(sum(ys) / 4, 1),
                      'w': round(max(xs) - min(xs), 1), 'h': round(max(ys) - min(ys), 1), 'facing': round(facing, 2)})
    render.marks = marks
    return img.resize(size, Image.LANCZOS)

def export_assets(out, step=5, angles=(350, 355, 0, 5, 10)):
    """Cuadros WebP + meta.json para app/src/main/assets/car (solo las vistas traseras que usa la app)."""
    import json
    os.makedirs(out, exist_ok=True)
    meta = {'step': step, 'w': 600, 'h': 480, 'frames': {}}
    for a in angles:
        im = render(a)
        im.save(os.path.join(out, f'v{a:03d}.webp'), 'WEBP', lossless=True, quality=100, method=6)
        alpha = im.getchannel('A').point(lambda v: 255 if v > 200 else 0)
        meta['frames'][str(a)] = {'bbox': list(alpha.getbbox()), 'lights': render.marks}
    with open(os.path.join(out, 'meta.json'), 'w') as f:
        json.dump(meta, f, separators=(',', ':'))

if __name__ == '__main__':
    if '--assets' in sys.argv:
        export_assets(sys.argv[1])
        sys.exit(0)
    out = sys.argv[1] if len(sys.argv) > 1 else 'frames'
    os.makedirs(out, exist_ok=True)
    angles = list(range(0, 360, 10))
    for a in angles:
        render(a).save(os.path.join(out, f'vitara_{a:03d}.png'), optimize=True)
    if '--sheet' in sys.argv:
        cols, tw, th = 6, 300, 240
        sheet = Image.new('RGB', (cols * tw, math.ceil(len(angles) / cols) * th), (17, 18, 20))
        for i, a in enumerate(angles):
            im = Image.open(os.path.join(out, f'vitara_{a:03d}.png')).resize((tw, th), Image.LANCZOS)
            sheet.paste(im, ((i % cols) * tw, (i // cols) * th), im)
        sheet.save(os.path.join(out, 'sheet.png'))
