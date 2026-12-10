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
RB = 0.06        # radio del hombro redondeado de la carrocería
rings = []
for z, w, ytop in ((ZR, W - c, 1.02), (ZR + c, W, 1.03), (ZF - 0.12, W, 0.98), (ZF, W - 0.06, 0.92)):
    r = RB
    rings.append([(-w, 0.42, z), (w, 0.42, z), (w, ytop - r, z), (w - 0.293 * r, ytop - 0.293 * r, z), (w - r, ytop, z),
                  (-w + r, ytop, z), (-w + 0.293 * r, ytop - 0.293 * r, z), (-w, ytop - r, z)])
loft(rings, WHITE)
# el hombro y el capó (caras largas) se parten a lo largo para que el orden de dibujo funcione con los pasos de rueda
def _lerp(p0, p1, t):
    return tuple(p0[k] + (p1[k] - p0[k]) * t for k in range(3))
_new = []
for poly, col, shd, bi in faces:
    zs = [q[2] for q in poly]
    if len(poly) == 4 and max(zs) - min(zs) > 1.0 and min(q[1] for q in poly) > 0.85:
        p = list(poly)
        if abs(p[0][2] - p[1][2]) > 1e-6:      # que p0-p1 y p3-p2 sean los bordes transversales
            p = p[1:] + p[:1]
        n = 12
        for i in range(n):
            t0, t1 = i / n, (i + 1) / n
            _new.append(([_lerp(p[0], p[3], t0), _lerp(p[1], p[2], t0), _lerp(p[1], p[2], t1), _lerp(p[0], p[3], t1)], col, shd, bi))
    else:
        _new.append((poly, col, shd, bi))
faces[:] = _new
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
    return 1.03 + (0.98 - 1.03) * (z - za) / (zb_ - za) - RB
faces[:] = [f for f in faces if not ((all(abs(p[0] - W) < 1e-6 for p in f[0]) or all(abs(p[0] + W) < 1e-6 for p in f[0])) and
                                     min(p[2] for p in f[0]) <= za + 1e-6 and max(p[2] for p in f[0]) >= zb_ - 1e-6)]
N = 60
zs = [za + (zb_ - za) * i / N for i in range(N + 1)]
for zc in WELLS:  # cortes siguiendo el arco (por ángulo) para que el borde sea curvo
    zs += [zc + RW * math.cos(math.pi * i / 32) for i in range(33)]
zs = sorted(set(round(z, 5) for z in zs))
for sd in (-1, 1):
    for z0, z1 in zip(zs, zs[1:]):
        # cubre barro negro a todo lo largo (bordea los pasos de rueda) y carrocería blanca arriba
        CL = 0.52
        b0, b1 = max(arch_y(z0), CL), max(arch_y(z1), CL)
        if arch_y(z0) < CL or arch_y(z1) < CL:
            quad([(sd * W, arch_y(z0), z0), (sd * W, arch_y(z1), z1), (sd * W, b1, z1), (sd * W, b0, z0)], TRIM, out=(sd, 0, 0))
        q = [(sd * W, b0, z0), (sd * W, b1, z1), (sd * W, side_top(z1), z1), (sd * W, side_top(z0), z0)]
        quad(q, WHITE, out=(sd, 0, 0))
    # separación de la puerta: líneas delantera y trasera, bajan hasta el cubrebarros
    SEAM = (150, 152, 156)
    xs_ = sd * (W + 0.003)
    zd0, zd1, yd0 = -0.55, 0.56, 0.52
    for zz in (zd0, zd1):
        quad([(xs_, yd0, zz - 0.008), (xs_, yd0, zz + 0.008), (xs_, side_top(zz), zz + 0.008), (xs_, side_top(zz), zz - 0.008)], SEAM, False, out=(sd, 0, 0), bias=0.08)
    # rejilla negra detrás de la puerta
    quad([(xs_, 0.92, -0.86), (xs_, 0.92, -0.66), (xs_, 0.99, -0.66), (xs_, 0.99, -0.86)], (26, 27, 30), False, out=(sd, 0, 0), bias=0.09)
    # manija de la puerta
    quad([(xs_, 0.90, zd0 + 0.08), (xs_, 0.90, zd0 + 0.24), (xs_, 0.94, zd0 + 0.24), (xs_, 0.94, zd0 + 0.08)], TRIM, False, out=(sd, 0, 0), bias=0.09)
    # interior del paso de rueda (techo curvo y pared interna oscuros) y moldura
    LINER = (14, 14, 16)
    for zc in WELLS:
        n = 16
        angs = [math.pi * i / n for i in range(n + 1)]
        pt = lambda a, r: (zc + r * math.cos(a), YC + r * math.sin(a))
        for a0, a1 in zip(angs, angs[1:]):
            (z0, y0), (z1, y1) = pt(a0, RW), pt(a1, RW)
            quad([(sd * W, y0, z0), (sd * (W - 0.20), y0, z0), (sd * (W - 0.20), y1, z1), (sd * W, y1, z1)],
                 LINER, False, out=(0, -(y0 + y1) / 2 + YC, -(z0 + z1) / 2 + zc), bias=0.0)
            quad([(sd * (W - 0.20), YC, zc), (sd * (W - 0.20), y0, z0), (sd * (W - 0.20), y1, z1)], LINER, False, out=(sd, 0, 0), bias=0.0)
            (i0, iy0), (i1, iy1) = pt(a0, RW - 0.01), pt(a1, RW - 0.01)
            (o0, oy0), (o1, oy1) = pt(a0, RW + 0.045), pt(a1, RW + 0.045)
            quad([(sd * (W + 0.01), iy0, i0), (sd * (W + 0.01), oy0, o0), (sd * (W + 0.01), oy1, o1), (sd * (W + 0.01), iy1, i1)],
                 TRIM, True, out=(sd, 0, 0), bias=0.15)
# moldura inferior y estribos
# parachoques trasero: perfil con el escalón (asiento) de borde redondeado, extruido a lo ancho
def bumper_rear():
    # arranca justo bajo las luces (0.565): el asiento queda a esa altura
    rr, zc, yc = 0.09, ZR - 0.01, 0.475         # radio y centro del redondeo superior trasero
    prof = [(ZR + 0.004, 0.32), (ZR - 0.06, 0.32), (ZR - 0.10, 0.36)]   # termina en la compuerta: no se dibuja dentro de la carrocería
    for i in range(7):                            # cuarto de círculo de la cara trasera al asiento
        a = math.pi - (math.pi / 2) * i / 6
        prof.append((zc + rr * math.cos(a), yc + rr * math.sin(a)))
    prof.append((ZR + 0.004, 0.565))
    xa, xb = -W - 0.015, W + 0.015
    A = [(xa, y, z) for z, y in prof]
    B = [(xb, y, z) for z, y in prof]
    n = len(prof)
    cen = ((xa + xb) / 2, 0.44, ZR - 0.04)
    base, seat = (30, 31, 34), (58, 60, 65)
    for i in range(n):
        poly = [A[i], A[(i + 1) % n], B[(i + 1) % n], B[i]]
        if 3 <= i <= 8:      # tramos del redondeo: degradado de la cara al asiento
            t = (i - 2) / 7
            col = tuple(round(base[k] + (seat[k] - base[k]) * t) for k in range(3))
        elif i == 9:         # asiento (escalón superior)
            col = seat
        else:
            col = base
        fc = [sum(q[k] for q in poly) / 4 for k in range(3)]
        quad(poly, col, out=sub(fc, cen), bias=0.25)   # por delante de la compuerta
    part([A, B], base, center=cen)
    for sx in (-1, 1):   # el parachoques envuelve la esquina achaflanada bajo las luces
        e = 0.006
        quad([(sx * (W - c - 0.012), 0.32, ZR - e - 0.012), (sx * (W + e), 0.32, ZR + c - e), (sx * (W + e), 0.565, ZR + c - e), (sx * (W - c - 0.012), 0.565, ZR - e - 0.012)],
             base, out=(sx, 0, -1), bias=0.3)
bumper_rear()
for sx in (-1, 1):   # extremos del parachoques que siguen por los costados
    box(min(sx * (W - 0.01), sx * (W + 0.015)), max(sx * (W - 0.01), sx * (W + 0.015)), 0.32, 0.565, ZR + c, ZR + 0.32, (30, 31, 34))
box(-W - 0.02, W + 0.02, 0.36, 0.52, ZF - 0.20, ZF + 0.10, TRIM)    # parachoques delantero
# habitáculo blanco; los vidrios van encima como paneles oscuros
gz_r, gz_f_bot, gz_f_top = ZR + 0.02, 0.62, 0.05
cab = [
    [(-W + 0.05, 1.02, gz_r), (W - 0.05, 1.02, gz_r), (W - 0.05, 1.02, gz_f_bot), (-W + 0.05, 1.02, gz_f_bot)],   # arranca donde termina el hombro redondeado
    [(-W + 0.08, 1.56, gz_r + 0.04), (W - 0.08, 1.56, gz_r + 0.04), (W - 0.08, 1.56, gz_f_top), (-W + 0.08, 1.56, gz_f_top)],
]
# techo redondeado: el habitáculo se cierra arriba con bordes curvos, sin techo sobresaliente
for k in range(1, 5):
    a = math.pi / 2 * k / 4
    r = 0.09
    dx, dy = r * (1 - math.cos(a)), r * math.sin(a)
    cab.append([(-W + 0.08 + dx, 1.56 + dy, gz_r + 0.04 + dx), (W - 0.08 - dx, 1.56 + dy, gz_r + 0.04 + dx),
                (W - 0.08 - dx, 1.56 + dy, gz_f_top - dx), (-W + 0.08 + dx, 1.56 + dy, gz_f_top - dx)])
loft(cab, WHITE)
# techo como el carro real: arco negro en los pilares traseros y dos barras transversales
RACK = (34, 35, 38)
tb = 0.028                                   # medio grosor del tubo del arco
xr = W - 0.06
zr0 = gz_r + 0.03
for zz in (zr0 + 0.10, zr0 + 1.30):          # barras transversales
    box(-xr + 0.10, xr - 0.10, 1.60, 1.64, zz - 0.025, zz + 0.025, RACK)
# parrilla de techo (canasta de tubos negros)
RACK_B = (40, 41, 45)
rx, rz0, rz1, t = W - 0.10, gz_r + 0.06, gz_f_top - 0.02, 0.022
yb, yt = 1.64, 1.74                      # base y borde superior de la canasta
for sx in (-1, 1):
    box(sx * rx - t, sx * rx + t, yt - 2 * t, yt, rz0, rz1, RACK_B)          # borde superior
    box(sx * rx - t, sx * rx + t, yb, yb + 2 * t, rz0, rz1, RACK_B)          # base
    for i in range(7):                                                     # postes
        zz = rz0 + i * (rz1 - rz0) / 6
        box(sx * rx - t, sx * rx + t, yb, yt, zz - t, zz + t, RACK_B)
for zz, y0 in ((rz0, yb), (rz1, yb)):                                       # marco trasero y delantero
    box(-rx, rx, yt - 2 * t, yt, zz - t, zz + t, RACK_B)
    box(-rx, rx, y0, y0 + 2 * t, zz - t, zz + t, RACK_B)
    for i in range(1, 6):
        xx = -rx + i * 2 * rx / 6
        box(xx - t, xx + t, yb, yt, zz - t, zz + t, RACK_B)
_n0 = len(faces)
for i in (0.9, 1.65, 2.4, 3.15):                                                # piso de la canasta: 4 barras finas y separadas
    zz = rz0 + i * (rz1 - rz0) / 4
    box(-rx + t, rx - t, yb + 0.012, yb + 0.037, zz - 0.016, zz + 0.016, RACK_B)
faces[_n0:] = [(p_, c_, s_, 0.5) for p_, c_, s_, b_ in faces[_n0:]]          # que el techo no las tape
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
# separación de la puerta en el habitáculo: sube por el pilar B, cruza bajo el techo y baja junto al parabrisas
SEAM2 = (150, 152, 156)
def seam(sd, pts, wdt=0.008):
    for (y0, z0), (y1, z1) in zip(pts, pts[1:]):
        dy, dz = y1 - y0, z1 - z0
        l = math.hypot(dy, dz) or 1
        ny, nz = -dz / l * wdt, dy / l * wdt
        q = [(y0 - ny, z0 - nz), (y1 - ny, z1 - nz), (y1 + ny, z1 + nz), (y0 + ny, z0 + nz)]
        quad([side_pt(sd * 1.001, y, z) for y, z in q], SEAM2, False, out=(sd, 0.1, 0), bias=0.7)
ytop_d = 1.555
for sd in (-1, 1):
    seam(sd, [(1.02, -0.55), (ytop_d, -0.55)])
    seam(sd, [(ytop_d, -0.55), (ytop_d, a_pillar_z(ytop_d) + 0.04)])
    seam(sd, [(ytop_d, a_pillar_z(ytop_d) + 0.04), (1.02, a_pillar_z(1.02) + 0.04)])
# parabrisas
def ws(f, x):
    return (x, 1.02 + 0.56 * f + 0.004, gz_f_bot - (gz_f_bot - gz_f_top) * f + 0.004)
hw = lambda f: W - 0.02 - 0.06 * f - 0.08
quad([ws(0.07, -hw(0.07)), ws(0.07, hw(0.07)), ws(0.93, hw(0.93)), ws(0.93, -hw(0.93))], GLASS, False, out=(0, 0.7, 0.7), bias=0.6)
# vidrio trasero (en el portón)
zb = gz_r - 0.006
quad([(-W + 0.12, 1.05, zb), (W - 0.12, 1.05, zb), (W - 0.12, 1.53, zb + 0.03), (-W + 0.12, 1.53, zb + 0.03)], GLASS, False, out=(0, 0, -1), bias=0.3)
quad([(-W + 0.20, 1.12, zb - 0.002), (W - 0.20, 1.12, zb - 0.002), (W - 0.20, 1.44, zb + 0.025), (-W + 0.20, 1.44, zb + 0.025)], (44, 50, 60), False, out=(0, 0, -1), bias=0.32)
# luces traseras verticales (rojo + ámbar) con marco rojo oscuro, en las esquinas
zl = ZR - 0.006
for s in (-1, 1):
    xa, xb = s * (W - c - 0.05), s * (W - c + 0.003)   # tramo trasero hasta la esquina
    p0, p1 = (s * (W - c), ZR), (s * W, ZR + c)
    for y0, y1, col, bi in ((0.565, 0.995, (120, 20, 26), 0.75), (0.58, 0.76, RED, 0.8), (0.77, 0.84, (214, 214, 206), 0.8), (0.85, 0.98, AMBER, 0.8)):
        e = 0.0015   # sobre la cara achaflanada de la esquina, al ras
        quad([(p0[0] + s * e, y0, p0[1] - e), (p1[0] + s * e, y0, p1[1] - e), (p1[0] + s * e, y1, p1[1] - e), (p0[0] + s * e, y1, p0[1] - e)],
             col, False, out=(s, 0, -1), bias=bi, tag={RED: ('red', s), AMBER: ('amber', s)}.get(col))
    quad([(xa - s * 0.012, 0.565, zl), (xb, 0.565, zl), (xb, 0.995, zl), (xa - s * 0.012, 0.995, zl)], (120, 20, 26), False, out=(0, 0, -1), bias=0.75)
    quad([(xa, 0.58, zl), (xb, 0.58, zl), (xb, 0.76, zl), (xa, 0.76, zl)], RED, False, out=(0, 0, -1), bias=0.8, tag=('red', s))
    quad([(xa, 0.77, zl), (xb, 0.77, zl), (xb, 0.84, zl), (xa, 0.84, zl)], (214, 214, 206), False, out=(0, 0, -1), bias=0.8)
    quad([(xa, 0.85, zl), (xb, 0.85, zl), (xb, 0.98, zl), (xa, 0.98, zl)], AMBER, False, out=(0, 0, -1), bias=0.8, tag=('amber', s))

def flat(points2d, z, color, bias):
    """Polígono plano sobre la cara trasera (x, y)."""
    quad([(x, y, z) for x, y in points2d], color, False, out=(0, 0, -1), bias=bias)

def disc(cx, cy, z, r, color, bias, seg=16):
    flat([(cx + r * math.cos(2 * math.pi * i / seg), cy + r * math.sin(2 * math.pi * i / seg)) for i in range(seg)], z, color, bias)

# reflejo en el vidrio trasero
zg = gz_r - 0.009
flat([(-0.70, 1.14), (-0.50, 1.14), (-0.30, 1.48), (-0.50, 1.48)], zg, (58, 66, 80), 0.35)
# caja negra de la luz de placa (hace de manija) y placa blanca a la izquierda
flat([(-0.68, 0.81), (-0.22, 0.81), (-0.22, 0.92), (-0.68, 0.92)], zl, (30, 31, 34), 0.4)
# cerradura del portón
disc(-0.60, 0.99, zl - 0.001, 0.022, (170, 174, 180), 0.45, 10)
# remolque bajo el parachoques
box(-0.06, 0.06, 0.30, 0.36, ZR - 0.16, ZR - 0.04, RIM)
# llanta de repuesto (a la derecha, montando sobre el vidrio), rin blanco con 6 pernos
SX, SY, SZ, SR, SW = 0.16, 0.86, ZR - 0.14, 0.34, 0.22
cylinder(SX, SY, SZ, SR, 'z', SW, TIRE, 28, bias=0.5)  # por delante del vidrio trasero
zf_ = SZ - SW / 2 - 0.004
disc(SX, SY, zf_, SR * 0.97, (40, 41, 44), 0.85, 28)     # forro negro
disc(SX, SY, zf_ - 0.002, SR * 0.90, (30, 31, 33), 0.87, 28)
# letra blanca "VITARA" del forro, convertida en franjas horizontales
def text_decal(txt, cx, cy, wdt, z, color, bias, rows=22):
    from PIL import ImageFont
    font = None
    for fp in ("/System/Library/Fonts/Supplemental/Arial Bold.ttf", "/Library/Fonts/Arial Bold.ttf"):
        if os.path.exists(fp):
            font = ImageFont.truetype(fp, rows * 2)
            break
    if font is None:
        return
    bx = font.getbbox(txt)
    m = Image.new('L', (bx[2] - bx[0] + 2, bx[3] - bx[1] + 2), 0)
    ImageDraw.Draw(m).text((-bx[0] + 1, -bx[1] + 1), txt, font=font, fill=255)
    m = m.resize((m.width * rows // m.height, rows))
    px = m.load()
    k = wdt / m.width
    h = m.height * k
    for j in range(m.height):
        i = 0
        while i < m.width:
            if px[i, j] > 110:
                i0 = i
                while i < m.width and px[i, j] > 110:
                    i += 1
                x0, x1 = cx - wdt / 2 + i0 * k, cx - wdt / 2 + i * k
                y1, y0 = cy + h / 2 - j * k, cy + h / 2 - (j + 1) * k
                flat([(x0, y0), (x1, y0), (x1, y1), (x0, y1)], z, color, bias)
            else:
                i += 1
# logo de Suzuki (la imagen que pasó Jack) sobre el forro, convertido en franjas con 3 tonos de cromo
def image_decal(path, cx, cy, hgt, z, bias, rows=60):
    if not os.path.exists(path):
        return
    im = Image.open(path).convert('RGBA')
    w = max(1, round(im.width * rows / im.height))
    small = im.resize((w, rows), Image.LANCZOS)
    g = Image.new('RGB', small.size, (255, 255, 255))
    g.paste(small, (0, 0), small)
    g = g.convert('L')
    m = small.getchannel('A').point(lambda v: 0 if v < 128 else 255)
    gp, ap = g.load(), m.load()
    class _M:  # vista de la máscara: (255,0,255) = transparente
        def __getitem__(self, ij):
            return (255, 0, 255) if ap[ij] == 0 else (0, 0, 0)
    mp = _M()
    k = hgt / rows
    wd = w * k
    tones = ((236, 238, 241), (196, 199, 205), (140, 144, 152))
    def tone(v):
        return 0 if v > 205 else (1 if v > 150 else 2)
    for j in range(rows):
        i = 0
        while i < w:
            if mp[i, j] != (255, 0, 255):
                t = tone(gp[i, j]); i0 = i
                while i < w and mp[i, j] != (255, 0, 255) and tone(gp[i, j]) == t:
                    i += 1
                x0, x1 = cx - wd / 2 + i0 * k, cx - wd / 2 + i * k
                y1, y0 = cy + hgt / 2 - j * k, cy + hgt / 2 - (j + 1) * k
                flat([(x0, y0), (x1, y0), (x1, y1), (x0, y1)], z, tones[t], bias)
            else:
                i += 1
LOGO = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'assets', 'logo_suzuki.png')
image_decal(LOGO, SX, SY, SR * 1.0, zf_ - 0.004, 1.2)
# frente: faros y parrilla
zf = ZF + 0.006
quad([(-0.40, 0.62, zf), (0.40, 0.62, zf), (0.40, 0.84, zf), (-0.40, 0.84, zf)], TRIM, False, out=(0, 0, 1), bias=0.3)
for s in (-1, 1):
    xa, xb = s * 0.44, s * (W - 0.10)
    quad([(xa, 0.64, zf), (xb, 0.64, zf), (xb, 0.84, zf), (xa, 0.84, zf)], LIGHT, False, out=(0, 0, 1), bias=0.3)
# espejos
def box_b(x0, x1, y0, y1, z0, z1, color, bias):
    """Caja con sesgo de profundidad, para piezas pequeñas pegadas a la carrocería."""
    cx, cy, cz = (x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2
    for f in ([(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0)], [(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)],
              [(x0, y0, z0), (x0, y1, z0), (x0, y1, z1), (x0, y0, z1)], [(x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (x1, y0, z1)],
              [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)], [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)]):
        fc = [sum(q[i] for q in f) / 4 for i in range(3)]
        quad(f, color, out=(fc[0] - cx, fc[1] - cy, fc[2] - cz), bias=bias)
def rrect(x0, x1, y0, y1, r, n=4):
    """Contorno de rectángulo con esquinas redondeadas (x, y)."""
    pts = []
    for cx, cy, a0 in ((x1 - r, y1 - r, 0), (x0 + r, y1 - r, 90), (x0 + r, y0 + r, 180), (x1 - r, y0 + r, 270)):
        for i in range(n + 1):
            a = math.radians(a0 + 90 * i / n)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts
for s in (-1, 1):
    # brazo corto pegado a la puerta y carcasa horizontal redondeada, vidrio hacia atrás
    box_b(min(s * W, s * (W + 0.06)), max(s * W, s * (W + 0.06)), 1.05, 1.09, 0.47, 0.52, TRIM, 0.7)
    xo0, xo1 = sorted((s * (W + 0.04), s * (W + 0.25)))
    ol = rrect(xo0, xo1, 1.04, 1.18, 0.045)
    zb0, zb1 = 0.44, 0.53
    nn = len(ol)
    cxm = (xo0 + xo1) / 2
    for i in range(nn):
        (xa_, ya_), (xb2, yb2) = ol[i], ol[(i + 1) % nn]
        mx, my = (xa_ + xb2) / 2, (ya_ + yb2) / 2
        quad([(xa_, ya_, zb0), (xb2, yb2, zb0), (xb2, yb2, zb1), (xa_, ya_, zb1)], TRIM, out=(mx - cxm, my - 1.11, 0), bias=0.72)
    quad([(x, y, zb1) for x, y in ol], TRIM, out=(0, 0, 1), bias=0.72)
    quad([(x, y, zb0) for x, y in ol], TRIM, out=(0, 0, -1), bias=0.72)
    quad([(x, y, zb0 - 0.003) for x, y in rrect(xo0 + 0.02, xo1 - 0.02, 1.06, 1.16, 0.03)], (70, 78, 92), False, out=(0, 0, -1), bias=0.74)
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
    # una entrada por luz (tipo + lado); junta el tramo trasero y el de la esquina, con sus polígonos en pantalla
    groups = {}
    for (kind, side), poly in markers:
        n = norm(cross(sub(poly[1], poly[0]), sub(poly[2], poly[0])))
        fc = tuple(sum(p[i] for p in poly) / len(poly) for i in range(3))
        facing = dot(norm(sub(cam, fc)), n)
        if facing < 0.15:
            continue
        pts = [proj(p) for p in poly]
        groups.setdefault((kind, side), []).append(([(q[0] / ss, q[1] / ss) for q in pts], facing))
    marks = []
    for (kind, side), items in groups.items():
        xs = [q[0] for pts, _ in items for q in pts]
        ys = [q[1] for pts, _ in items for q in pts]
        marks.append({'kind': kind, 'side': side, 'x': round((min(xs) + max(xs)) / 2, 1), 'y': round((min(ys) + max(ys)) / 2, 1),
                      'w': round(max(xs) - min(xs), 1), 'h': round(max(ys) - min(ys), 1),
                      'facing': round(max(f for _, f in items), 2),
                      'polys': [[round(v, 1) for q in pts for v in q] for pts, _ in items]})
    render.marks = marks
    # punto de fuga del eje del carro (hacia adelante, a la altura del suelo): las estelas salen de ahí
    vx, vy = proj((0.0, 0.4, 1e5))[:2]
    render.vp = [round(vx / ss, 1), round(vy / ss, 1)]
    return img.resize(size, Image.LANCZOS)

def export_assets(out, step=2, angles=tuple(range(338, 360, 2)) + tuple(range(0, 23, 2))):
    """Cuadros WebP + meta.json para app/src/main/assets/car (solo las vistas traseras que usa la app)."""
    import json
    os.makedirs(out, exist_ok=True)
    meta = {'step': step, 'w': 600, 'h': 480, 'frames': {}}
    for a in angles:
        im = render(a)
        im.save(os.path.join(out, f'v{a:03d}.webp'), 'WEBP', lossless=True, quality=100, method=6)
        alpha = im.getchannel('A').point(lambda v: 255 if v > 200 else 0)
        meta['frames'][str(a)] = {'bbox': list(alpha.getbbox()), 'lights': render.marks, 'vp': render.vp}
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
