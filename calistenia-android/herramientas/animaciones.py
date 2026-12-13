"""
Genera las animaciones de los ejercicios (figura de palitos) como JSON para la app.

Cada ejercicio se describe con unas pocas poses clave (posición de la cadera, ángulo del
tronco y objetivos de manos y pies). Este script interpola entre ellas, resuelve los brazos
y piernas con cinemática inversa de dos segmentos y guarda todos los fotogramas con las
coordenadas de cada articulación, así la app solo tiene que interpolar puntos y dibujar.

Uso:  python3 herramientas/animaciones.py [carpeta_de_vistas_previas]
Salida: app/src/main/assets/animaciones.json
"""
import json, math, os, sys

T, NH, UA, FA, TH, SH = 26, 9, 14, 13, 18, 18   # longitudes: tronco, cuello-cabeza, brazo, antebrazo, muslo, pierna
SUELO = 90
ANCHO = 140


def d(a):
    r = math.radians(a)
    return math.cos(r), math.sin(r)


def mas(p, l, a):
    c, s = d(a)
    return (p[0] + l * c, p[1] + l * s)


def ang(p, q):
    return math.degrees(math.atan2(q[1] - p[1], q[0] - p[0]))


def ik(raiz, obj, l1, l2, s):
    """Dos segmentos desde raiz hacia obj. s=+1 / -1 elige hacia qué lado se dobla la articulación."""
    dx, dy = obj[0] - raiz[0], obj[1] - raiz[1]
    dist = max(abs(l1 - l2) + 1e-3, min(l1 + l2 - 1e-3, math.hypot(dx, dy)))
    a = math.degrees(math.atan2(dy, dx))
    alfa = math.degrees(math.acos((l1 * l1 + dist * dist - l2 * l2) / (2 * l1 * dist)))
    medio = mas(raiz, l1, a - s * alfa)
    fin = mas(medio, l2, ang(medio, (raiz[0] + dist * math.cos(math.radians(a)), raiz[1] + dist * math.sin(math.radians(a)))))
    return medio, fin


def resolver(p):
    """Pose paramétrica -> puntos de las articulaciones."""
    hip = p['hip']
    t = p['t'] if 'neck' not in p else ang(hip, p['neck'])
    neck = mas(hip, T, t)
    head = mas(neck, NH, t + p.get('head', 0))
    sw, hw = p.get('sw', 0), p.get('hw', 0)
    if p.get('front'):
        sh = [(neck[0] - sw, neck[1] + 2), (neck[0] + sw, neck[1] + 2)]
        hp = [(hip[0] - hw, hip[1]), (hip[0] + hw, hip[1])]
    else:
        sh, hp = [neck, neck], [hip, hip]
    pts = {'HEAD': head, 'NECK': neck, 'HIP': hip}

    def miembro(raiz, spec, l1, l2):
        if spec[0] == 'ang':
            m = mas(raiz, l1, spec[1])
            return m, mas(m, l2, spec[2])
        if spec[0] == 'at':
            ref = pts[spec[1]]
            return ik(raiz, (ref[0] + spec[2], ref[1] + spec[3]), l1, l2, spec[4])
        return ik(raiz, (spec[1], spec[2]), l1, l2, spec[3])

    for i in (0, 1):
        k, f = miembro(hp[i], p.get('legs', [('ang', 90, 90)] * 2)[i], TH, SH)
        pts['HP%d' % (i + 1)], pts['KN%d' % (i + 1)], pts['FT%d' % (i + 1)] = hp[i], k, f
    for i in (0, 1):
        e, h = miembro(sh[i], p.get('arms', [('ang', 90, 90)] * 2)[i], UA, FA)
        pts['SH%d' % (i + 1)], pts['EL%d' % (i + 1)], pts['HA%d' % (i + 1)] = sh[i], e, h
    return pts


ORDEN = ['HEAD', 'NECK', 'HIP', 'SH1', 'EL1', 'HA1', 'SH2', 'EL2', 'HA2', 'HP1', 'KN1', 'FT1', 'HP2', 'KN2', 'FT2']


def a_angulos(p, i, tipo):
    """Convierte un miembro a ('ang', a1, a2) para poder interpolar entre tipos distintos."""
    pts = resolver(p)
    if tipo == 'legs':
        r, m, f = pts['HP%d' % (i + 1)], pts['KN%d' % (i + 1)], pts['FT%d' % (i + 1)]
    else:
        r, m, f = pts['SH%d' % (i + 1)], pts['EL%d' % (i + 1)], pts['HA%d' % (i + 1)]
    return ('ang', ang(r, m), ang(m, f))


def lerp_ang(a, b, f):
    dif = (b - a + 180) % 360 - 180
    return a + dif * f


def mezclar(a, b, f):
    p = {}
    for k in set(a) | set(b):
        va, vb = a.get(k, b.get(k)), b.get(k, a.get(k))
        if k in ('arms', 'legs'):
            out = []
            for i in (0, 1):
                sa, sb = va[i], vb[i]
                if sa[0] != sb[0] or (sa[0] == 'at' and sa[1] != sb[1]):
                    sa, sb = a_angulos(a, i, k), a_angulos(b, i, k)
                if sa[0] == 'ang':
                    out.append(('ang', lerp_ang(sa[1], sb[1], f), lerp_ang(sa[2], sb[2], f)))
                elif sa[0] == 'at':
                    out.append(('at', sa[1], sa[2] + (sb[2] - sa[2]) * f, sa[3] + (sb[3] - sa[3]) * f, sb[4] if f > 0.5 else sa[4]))
                else:
                    out.append(('to', sa[1] + (sb[1] - sa[1]) * f, sa[2] + (sb[2] - sa[2]) * f, sb[3] if f > 0.5 else sa[3]))
            p[k] = out
        elif k in ('hip', 'neck'):
            p[k] = (va[0] + (vb[0] - va[0]) * f, va[1] + (vb[1] - va[1]) * f)
        elif k == 't':
            p[k] = lerp_ang(va, vb, f)
        elif isinstance(va, (int, float)) and not isinstance(va, bool):
            p[k] = va + (vb - va) * f
        else:
            p[k] = va
    return p


def animar(claves, pasos=14, lineal=False):
    """claves: lista de (pose, espera_en_fotogramas, fotogramas_hasta_la_siguiente o None)."""
    frames = []
    n = len(claves)
    for i, c in enumerate(claves):
        pose, espera = c[0], c[1] if len(c) > 1 else 0
        tr = c[2] if len(c) > 2 and c[2] else pasos
        sig = claves[(i + 1) % n][0]
        for _ in range(espera + 1):
            frames.append(resolver(pose))
        for j in range(1, tr):
            f = j / tr
            if not lineal:
                f = f * f * (3 - 2 * f)
            frames.append(resolver(mezclar(pose, sig, f)))
    curvas = []
    for i, c in enumerate(claves):
        pose = c[0]
    return frames


# ------------------------------------------------------------------ ayudantes de poses

def de_pie(x=60, **kw):
    p = dict(hip=(x, SUELO - TH - SH), t=-90, legs=[('to', x + 1, SUELO, 1), ('to', x - 1, SUELO, 1)],
             arms=[('ang', 95, 95), ('ang', 92, 92)])
    p.update(kw)
    return p


def frente(x=70, **kw):
    p = dict(front=True, sw=8, hw=5, hip=(x, SUELO - TH - SH), t=-90,
             legs=[('to', x - 6, SUELO, -1), ('to', x + 6, SUELO, 1)],
             arms=[('ang', 100, 95), ('ang', 80, 85)])
    p.update(kw)
    return p


def recta(pie, phi, largo):
    """Punto a 'largo' unidades desde el pie a lo largo de una línea inclinada phi grados sobre la horizontal."""
    return mas(pie, largo, -phi)


def cuerpo_recto(pie, phi, **kw):
    """Cuerpo recto apoyado en los pies (plancha, flexiones…), mirando a la derecha."""
    hip = recta(pie, phi, TH + SH - 0.02)
    p = dict(hip=hip, t=-phi, legs=[('to', pie[0], pie[1], 1), ('to', pie[0] - 0.5, pie[1], 1)])
    p.update(kw)
    return p


def rodillas_recto(rodilla, phi, pie, **kw):
    hip = recta(rodilla, phi, TH)
    p = dict(hip=hip, t=-phi, legs=[('to', pie[0], pie[1], -1), ('to', pie[0] - 1, pie[1], -1)])
    p.update(kw)
    return p


def cuello(p):
    return resolver(p)['NECK']


def manos_en(x, y, s=-1, x2=None):
    return [('to', x, y, s), ('to', x if x2 is None else x2, y, s)]


EJ = {}


def ej(nombre, claves, props=(), pasos=14, lineal=False, suelo=True, ms=60):
    EJ[nombre] = dict(claves=claves, props=list(props), pasos=pasos, lineal=lineal, suelo=suelo, ms=ms)


# ------------------------------------------------------------------ props
def pared(x):
    return ['R', x, 5, 6, SUELO - 5]


def mesa(x1, x2, y):
    return [['R', x1, y, x2 - x1, 4], ['R', x1 + 3, y, 3, SUELO - y], ['R', x2 - 6, y, 3, SUELO - y]]


def silla(x, y=66, ancho=20, respaldo=-1):
    """Silla con el asiento en y; respaldo a la izquierda (-1) o derecha (1)."""
    r = [['R', x, y, ancho, 3], ['R', x + 1, y, 2.5, SUELO - y], ['R', x + ancho - 3.5, y, 2.5, SUELO - y]]
    bx = x if respaldo < 0 else x + ancho - 2.5
    r.append(['R', bx, y - 22, 2.5, 22])
    return r


def escalon(x, ancho, y):
    return [['R', x, y, ancho, SUELO - y]]


def barra(x1, x2, y):
    return [['L', x1, y, x2, y], ['L', x1, y, x1, y - 8], ['L', x2, y, x2, y - 8]]


# =================================================================== EMPUJE

def flexion_inclinada(pie, mano, d_arriba, d_abajo, props, rod=None, margen=3, codo=-1, phi_min=0):
    def phi_para(dist):
        mejor, err = 0, 1e9
        for k in range(int(phi_min * 10), 900):
            phi = k / 10
            p = cuerpo_recto(pie, phi) if rod is None else rodillas_recto(rod, phi, pie)
            n = cuello(p)
            e = abs(math.hypot(n[0] - mano[0], n[1] - mano[1]) - dist)
            if n[1] > mano[1] - margen:
                e += 1000
            if e < err:
                mejor, err = phi, e
        return mejor

    def pose(dist):
        phi = phi_para(dist)
        p = cuerpo_recto(pie, phi) if rod is None else rodillas_recto(rod, phi, pie)
        p['arms'] = [('to', mano[0], mano[1], codo), ('to', mano[0] - 1, mano[1], codo)]
        return p

    return [(pose(d_arriba), 4), (pose(d_abajo), 2)], props


c, pr = flexion_inclinada((66, SUELO), (116, 36), 26.7, 11, [pared(118)], margen=-100, codo=-1, phi_min=40)
ej("Flexiones en pared", c, pr)
c, pr = flexion_inclinada((30, SUELO), (102, 60), 26, 9, mesa(100, 136, 60))
ej("Flexiones inclinadas (mesa)", c, pr)
c, pr = flexion_inclinada((26, SUELO), (98, 70), 26, 8, silla(96, 70, 26, 1))
ej("Flexiones inclinadas (silla o escalón)", c, pr)
c, pr = flexion_inclinada((26, SUELO - 1), (84, SUELO), 26, 8, [], rod=(44, SUELO - 1))
ej("Flexiones de rodillas", c, pr)
c, pr = flexion_inclinada((26, SUELO), (90, SUELO), 26, 8, [])
ej("Flexiones completas", c, pr)
c, pr = flexion_inclinada((22, 72), (92, SUELO), 26, 8, escalon(8, 22, 72))
ej("Flexiones con pies elevados", c, pr)
c, pr = flexion_inclinada((28, SUELO), (86, SUELO), 26, 9, [])
ej("Flexiones diamante", c, pr)

# =================================================================== PIERNAS

brazos_delante = [('ang', 0, 0), ('ang', 4, 2)]
sentado = dict(hip=(46, 66), t=-62, legs=[('to', 63, SUELO, 1), ('to', 61, SUELO, 1)], arms=brazos_delante)
ej("Sentadilla a silla", [(de_pie(62, arms=[('ang', 90, 90), ('ang', 92, 92)]), 4), (sentado, 4)],
   silla(24, 68, 24, -1))
abajo = dict(hip=(44, 68), t=-55, legs=[('to', 63, SUELO, 1), ('to', 61, SUELO, 1)], arms=brazos_delante)
ej("Sentadilla libre", [(de_pie(62, arms=brazos_delante), 4), (abajo, 1)])
ej("Sentadilla con pausa", [(de_pie(62, arms=brazos_delante), 4), (abajo, 40)])

zancada_arriba = dict(hip=(62, 57), t=-90, legs=[('to', 78, SUELO, 1), ('to', 42, SUELO - 1, 1)],
                      arms=[('ang', 95, 80), ('ang', 92, 80)])
zancada_abajo = dict(hip=(61, 70), t=-90, legs=[('to', 78, SUELO, 1), ('to', 42, SUELO - 1, 1)],
                     arms=[('ang', 95, 80), ('ang', 92, 80)])
ej("Zancada estática", [(zancada_arriba, 4), (zancada_abajo, 2)])
bulg_arriba = dict(hip=(64, 56), t=-84, legs=[('to', 82, SUELO, 1), ('to', 32, 64, 1)], arms=[('ang', 90, 80), ('ang', 92, 80)])
bulg_abajo = dict(hip=(60, 70), t=-72, legs=[('to', 82, SUELO, 1), ('to', 32, 64, 1)], arms=[('ang', 80, 70), ('ang', 82, 70)])
ej("Sentadilla búlgara", [(bulg_arriba, 4), (bulg_abajo, 2)], silla(16, 66, 22, -1))
pistol_arriba = de_pie(62, legs=[('ang', 60, 70), ('to', 61, SUELO, 1)], arms=brazos_delante)
pistol_abajo = dict(hip=(46, 64), t=-60, legs=[('ang', 8, 10), ('to', 62, SUELO, 1)], arms=brazos_delante)
ej("Sentadilla a una pierna a caja", [(pistol_arriba, 4), (pistol_abajo, 4)], silla(24, 68, 24, -1))

# =================================================================== TIRÓN

POMO = (122, 50)


def remo_toalla(inclin, d_mano, s):
    pie = (98, SUELO)
    hip = mas(pie, TH + SH, -90 - inclin)
    p = dict(hip=hip, t=-90 - inclin, legs=[('to', 99, SUELO, 1), ('to', 97, SUELO, 1)])
    n = mas(hip, T, -90 - inclin)
    a = ang(n, POMO)
    m = mas(n, d_mano, a)
    p['arms'] = [('to', m[0], m[1] + 1, s), ('to', m[0], m[1] - 1, s)]
    return p


ej("Remo con toalla en la puerta", [(remo_toalla(26, 26.5, 1), 4), (remo_toalla(14, 9, 1), 2)],
   [['R', 124, 5, 8, SUELO - 5], ['C', 122, 50, 2.5], ['T', 122, 50]])


def remo_mesa(phi, rodillas):
    if rodillas:
        f = phi / 24
        hip = (56, SUELO - 6 - 8 * f)
        p = dict(hip=hip, t=-6 - 22 * f, legs=[('to', 36, SUELO, -1), ('to', 34, SUELO, -1)])
    else:
        pie = (22, SUELO - 1)
        p = cuerpo_recto(pie, phi)
    p['arms'] = manos_en(86, 52, -1)
    p['head'] = 0
    return p


mesa_baja = mesa(76, 136, 48)
ej("Remo invertido bajo mesa (rodillas dobladas)", [(remo_mesa(4, True), 4), (remo_mesa(24, True), 2)], mesa_baja)
ej("Remo invertido (piernas estiradas)", [(remo_mesa(13, False), 4), (remo_mesa(23, False), 2)], mesa_baja)

BARRA_Y = 8


def colgado(sube, rod=10):
    hombro_y = BARRA_Y + 26 - sube
    hip = (70, hombro_y + T)
    return dict(hip=hip, t=-90, legs=[('ang', 90 - rod, 90 + rod * 2), ('ang', 92 - rod, 92 + rod * 2)],
                arms=[('to', 64, BARRA_Y, -1), ('to', 76, BARRA_Y, -1)])


ej("Colgado activo en barra", [(colgado(0), 10), (colgado(4), 30)], barra(40, 100, BARRA_Y), suelo=False)
arriba_barra = colgado(24, 20)
ej("Dominadas negativas", [(arriba_barra, 8, 50), (colgado(0, 10), 6, 12)], barra(40, 100, BARRA_Y), suelo=False)
ej("Dominadas", [(colgado(0, 10), 4, 16), (arriba_barra, 3, 16)], barra(40, 100, BARRA_Y), suelo=False)

# =================================================================== CADERA

HOMBRO_SUELO = (32, SUELO - 4)


def tumbado_rodillas(cadera_y, pierna1=None, mano=(56, SUELO - 1)):
    hip = (58, cadera_y)
    p = dict(hip=hip, neck=HOMBRO_SUELO, head=-8 if cadera_y < 80 else 0,
             legs=[pierna1 or ('to', 80, SUELO, 1), ('to', 79, SUELO, 1)],
             arms=[('to', mano[0], mano[1], 1), ('to', mano[0] - 1, mano[1], 1)])
    return p


ej("Puente de glúteo", [(tumbado_rodillas(SUELO - 5), 3), (tumbado_rodillas(66), 4)])
ej("Puente de glúteo con pausa", [(tumbado_rodillas(SUELO - 5), 3), (tumbado_rodillas(66), 40)])
ej("Puente a una pierna", [(tumbado_rodillas(SUELO - 5, ('ang', -40, -40)), 3), (tumbado_rodillas(66, ('ang', -30, -30)), 4)])
pm_arriba = de_pie(60, legs=[('to', 61, SUELO, 1), ('ang', 92, 92)], arms=[('ang', 92, 90), ('ang', 90, 90)])
pm_abajo = dict(hip=(58, 56), t=-12, legs=[('to', 63, SUELO, 1), ('ang', 172, 172)], arms=[('ang', 88, 88), ('ang', 86, 86)])
ej("Peso muerto a una pierna", [(pm_arriba, 4), (pm_abajo, 6)], [pared(118)])

# =================================================================== CORE


def tumbado(cadera=(62, SUELO - 4), t=178, brazos=(('ang', -90, -90), ('ang', -92, -92)),
            piernas=(('ang', -90, 0), ('ang', -88, 2)), head=0, c=0):
    return dict(hip=cadera, t=t, arms=list(brazos), legs=list(piernas), head=head, c=c)


neutro = tumbado()
ladoA = tumbado(brazos=(('ang', 178, 178), ('ang', -92, -92)), piernas=(('ang', -90, 0), ('ang', -6, -6)))
ladoB = tumbado(brazos=(('ang', -90, -90), ('ang', 178, 178)), piernas=(('ang', -6, -6), ('ang', -88, 2)))
ej("Dead bug", [(neutro, 2), (ladoA, 6), (neutro, 2), (ladoB, 6)])


def antebrazos(p):
    n = cuello(p)
    p['arms'] = [('to', n[0] + 13, SUELO - 1, -1), ('to', n[0] + 12, SUELO - 1, -1)]
    return p


ej("Plancha de rodillas", [(antebrazos(rodillas_recto((50, SUELO - 1), 19, (30, SUELO - 1))), 6),
                           (antebrazos(rodillas_recto((50, SUELO - 1), 19.8, (30, SUELO - 1))), 6)], pasos=24)
ej("Plancha", [(antebrazos(cuerpo_recto((28, SUELO), 12.6)), 6), (antebrazos(cuerpo_recto((28, SUELO), 13.2)), 6)], pasos=24)

tap_base = cuerpo_recto((28, SUELO), 23, arms=manos_en(87, SUELO, 1))
tap1 = cuerpo_recto((28, SUELO), 23, arms=[('at', 'NECK', 1, 4, -1), ('to', 87, SUELO, 1)])
tap2 = cuerpo_recto((28, SUELO), 23, arms=[('to', 87, SUELO, 1), ('at', 'NECK', 1, 4, -1)])
ej("Plancha con toque de hombro", [(tap_base, 2), (tap1, 3), (tap_base, 2), (tap2, 3)])

elev_abajo = tumbado(brazos=(('to', 60, SUELO - 1, 1), ('to', 59, SUELO - 1, 1)), piernas=(('ang', -4, -4), ('ang', -3, -3)))
elev_arriba = tumbado(brazos=(('to', 60, SUELO - 1, 1), ('to', 59, SUELO - 1, 1)), piernas=(('ang', -84, -84), ('ang', -83, -83)))
ej("Elevación de piernas tumbado", [(elev_abajo, 3, 20), (elev_arriba, 2, 20)])
hollow = tumbado(cadera=(66, SUELO - 6), t=-160, brazos=(('ang', -165, -165), ('ang', -164, -164)),
                 piernas=(('ang', -18, -18), ('ang', -17, -17)), head=-4, c=-3)
hollow2 = tumbado(cadera=(66, SUELO - 6), t=-163, brazos=(('ang', -168, -168), ('ang', -167, -167)),
                  piernas=(('ang', -21, -21), ('ang', -20, -20)), head=-4, c=-3)
ej("Hollow hold", [(hollow, 8), (hollow2, 8)], pasos=20)

# =================================================================== CARDIO


def marcha(lado, alto=0, x=62):
    rod = ('ang', -10 - alto, 90 - alto * 0.5)
    apoyo = ('to', x, SUELO, 1)
    brazo_d, brazo_a = ('ang', 60, -20), ('ang', 120, 100)
    if lado == 0:
        return de_pie(x, hip=(x, 54 - 1), legs=[rod, apoyo], arms=[brazo_a, brazo_d])
    if lado == 1:
        return de_pie(x, hip=(x, 54 - 1), legs=[apoyo, rod], arms=[brazo_d, brazo_a])
    return de_pie(x, arms=[('ang', 92, 88), ('ang', 88, 90)])


ej("Marcha en el sitio con brazos", [(marcha(0), 1), (marcha(2), 0), (marcha(1), 1), (marcha(2), 0)], pasos=9)
ESC = 78
s1 = de_pie(50, arms=[('ang', 95, 90), ('ang', 88, 90)])
s2 = de_pie(50, legs=[('to', 76, ESC, 1), ('to', 49, SUELO, 1)], arms=[('ang', 70, 40), ('ang', 110, 100)])
s3 = de_pie(76, hip=(76, ESC - 36), legs=[('to', 77, ESC, 1), ('to', 75, ESC, 1)], arms=[('ang', 95, 90), ('ang', 88, 90)])
s4 = de_pie(64, hip=(66, ESC - 33), legs=[('to', 77, ESC, 1), ('to', 52, SUELO, 1)], arms=[('ang', 110, 100), ('ang', 70, 40)])
ej("Subir escalón", [(s1, 2), (s2, 0), (s3, 2), (s4, 0)], escalon(68, 34, ESC), pasos=12)

jj0 = frente(70, arms=[('ang', 100, 95), ('ang', 80, 85)])
jj1 = frente(70, legs=[('to', 56, SUELO, -1), ('to', 76, SUELO, 1)], arms=[('ang', -125, -110), ('ang', -55, -70)])
jj2 = frente(70, legs=[('to', 64, SUELO, -1), ('to', 84, SUELO, 1)], arms=[('ang', -125, -110), ('ang', -55, -70)])
ej("Jumping jacks sin salto", [(jj0, 1), (jj1, 2), (jj0, 1), (jj2, 2)], pasos=10)
jjs = frente(70, hip=(70, 50), legs=[('to', 56, SUELO, -1), ('to', 84, SUELO, 1)], arms=[('ang', -125, -110), ('ang', -55, -70)])
jja = frente(70, hip=(70, 46), legs=[('to', 66, SUELO - 6, -1), ('to', 74, SUELO - 6, 1)], arms=[('ang', 160, 120), ('ang', 20, 60)])
ej("Jumping jacks", [(frente(70, hip=(70, 55)), 0), (jja, 0), (jjs, 1), (jja, 0)], pasos=6)

esc_base = cuerpo_recto((28, SUELO), 24, arms=manos_en(87, SUELO, 1))
esc1 = cuerpo_recto((28, SUELO), 24, arms=manos_en(87, SUELO, 1), legs=[('to', 62, SUELO - 4, 1), ('to', 27, SUELO, 1)])
esc2 = cuerpo_recto((28, SUELO), 24, arms=manos_en(87, SUELO, 1), legs=[('to', 29, SUELO, 1), ('to', 60, SUELO - 4, 1)])
ej("Escaladores lentos", [(esc_base, 1), (esc1, 2), (esc_base, 1), (esc2, 2)], pasos=10)

b0 = de_pie(70, arms=[('ang', 92, 90), ('ang', 90, 90)])
b1 = dict(hip=(64, 68), t=-30, legs=[('to', 71, SUELO, 1), ('to', 69, SUELO, 1)], arms=manos_en(92, SUELO, -1))
b2 = cuerpo_recto((60, SUELO), 40, arms=manos_en(92, SUELO, 1), legs=[('to', 71, SUELO, 1), ('to', 40, SUELO, 1)])
b3 = cuerpo_recto((32, SUELO), 24, arms=manos_en(92, SUELO, 1))
ej("Burpees sin salto", [(b0, 2), (b1, 1), (b2, 0), (b3, 3), (b2, 0), (b1, 1)], pasos=11)

# =================================================================== CALENTAMIENTO

circ = [(de_pie(62, arms=[('ang', a, a), ('ang', a, a)]), 0) for a in (90, 180, 270, 360)]
ej("Círculos de brazos", circ, pasos=10, lineal=True)
caderas = []
for k in range(4):
    a = k * 90
    dx, dy = 5 * math.cos(math.radians(a)), 2 * math.sin(math.radians(a))
    caderas.append((frente(70, hip=(70 + dx, 54 + dy), t=-90 - dx * 1.6,
                           legs=[('to', 63, SUELO, -1), ('to', 77, SUELO, 1)],
                           arms=[('at', 'HIP', -8, -2, -1), ('at', 'HIP', 8, -2, 1)]), 0))
ej("Círculos de cadera", caderas, pasos=12, lineal=True)
ej("Marcha elevando rodillas", [(marcha(0, 12), 1), (marcha(2), 0), (marcha(1, 12), 1), (marcha(2), 0)], pasos=9)
media = dict(hip=(52, 62), t=-72, legs=[('to', 63, SUELO, 1), ('to', 61, SUELO, 1)], arms=brazos_delante)
ej("Sentadillas parciales", [(de_pie(62, arms=brazos_delante), 2), (media, 1)], pasos=12)


def cuadrupedia(c, cabeza):
    p = dict(hip=(46, SUELO - TH), neck=(70, SUELO - UA - FA), c=c, head=cabeza,
             legs=[('ang', 90, 180), ('ang', 91, 180)], arms=manos_en(71, SUELO, -1))
    return p


ej("Gato-vaca", [(cuadrupedia(-8, 45), 6, 22), (cuadrupedia(6, -35), 6, 22)])
rot = []
for sw, hd in ((8, 0), (2, 0), (8, 0), (2, 0)):
    rot.append((frente(70, sw=sw, legs=[('to', 60, SUELO, -1), ('to', 80, SUELO, 1)],
                       arms=[('at', 'NECK', 6, 6, 1), ('at', 'NECK', -6, 7, -1)]), 4))
ej("Rotaciones de tronco", rot, pasos=14)

# =================================================================== ESTIRAMIENTOS

marco = [['R', 97, 5, 6, SUELO - 5]]
pecho0 = de_pie(82, arms=[('to', 96, 15, -1), ('ang', 92, 90)])
pecho1 = de_pie(82, hip=(85, 54), t=-80, legs=[('to', 82, SUELO, 1), ('to', 80, SUELO, 1)], arms=[('to', 96, 15, -1), ('ang', 100, 95)])
ej("Pecho en el marco de la puerta", [(pecho0, 6, 30), (pecho1, 40, 30)], marco)
quad = de_pie(70, legs=[('ang', 96, -100), ('to', 70, SUELO, 1)], arms=[('at', 'FT1', 0, 1, -1), ('to', 96, 34, -1)])
quad2 = de_pie(70, legs=[('ang', 100, -96), ('to', 70, SUELO, 1)], arms=[('at', 'FT1', 0, 1, -1), ('to', 96, 34, -1)])
ej("Cuádriceps de pie", [(quad, 20), (quad2, 20)], [pared(98)], pasos=20)
isq0 = de_pie(56, legs=[('to', 86, 72, 1), ('to', 55, SUELO, 1)], arms=[('ang', 92, 90), ('ang', 90, 88)])
isq1 = dict(hip=(57, 55), t=-30, legs=[('to', 86, 72, 1), ('to', 55, SUELO, 1)], arms=[('ang', 60, 40), ('ang', 62, 40)])
ej("Isquiotibiales", [(isq0, 4, 26), (isq1, 40, 26)], escalon(80, 26, 72))
flex0 = dict(hip=(54, 72), t=-90, legs=[('to', 82, SUELO, 1), ('ang', 116, 180)], arms=[('to', 78, 68, -1), ('to', 77, 68, -1)])
flex1 = dict(hip=(60, 74), t=-98, legs=[('to', 82, SUELO, 1), ('ang', 128, 180)], arms=[('to', 80, 68, -1), ('to', 79, 68, -1)])
ej("Flexor de cadera", [(flex0, 6, 26), (flex1, 40, 26)])
nino0 = dict(hip=(60, SUELO - TH - 1), t=-90, legs=[('ang', 90, 180), ('ang', 91, 180)], arms=[('ang', -90, -90), ('ang', -92, -92)])
nino1 = dict(hip=(50, 80), t=-8, c=-3, head=25, legs=[('ang', 25, 180), ('ang', 26, 180)],
             arms=[('to', 100, SUELO - 1, 1), ('to', 99, SUELO - 1, 1)])
ej("Postura del niño", [(nino0, 4, 30), (nino1, 40, 30)])


# =================================================================== exportar

def exportar(salida, previas=None):
    out = {}
    for nombre, e in EJ.items():
        frames = animar(e['claves'], e['pasos'], e['lineal'])
        curvas = []
        # curvatura del tronco interpolada a la par que la pose
        claves = e['claves']
        for i, c in enumerate(claves):
            espera = c[1] if len(c) > 1 else 0
            tr = c[2] if len(c) > 2 and c[2] else e['pasos']
            ca, cb = c[0].get('c', 0), claves[(i + 1) % len(claves)][0].get('c', 0)
            curvas += [ca] * (espera + 1)
            for j in range(1, tr):
                f = j / tr
                if not e['lineal']:
                    f = f * f * (3 - 2 * f)
                curvas.append(ca + (cb - ca) * f)
        fr = []
        for pts, cv in zip(frames, curvas):
            fila = []
            for k in ORDEN:
                fila += [round(pts[k][0], 1), round(pts[k][1], 1)]
            fila.append(round(cv, 1))
            fr.append(fila)
        out[nombre] = dict(ms=e['ms'], suelo=e['suelo'], props=e['props'], frames=fr)
        if previas:
            vista_previa(nombre, out[nombre], previas)
    os.makedirs(os.path.dirname(salida), exist_ok=True)
    with open(salida, 'w', encoding='utf-8') as f:
        json.dump(out, f, ensure_ascii=False, separators=(',', ':'))
    print(len(out), 'ejercicios,', sum(len(v['frames']) for v in out.values()), 'fotogramas,',
          os.path.getsize(salida) // 1024, 'KB')


def vista_previa(nombre, a, carpeta):
    from PIL import Image, ImageDraw
    E = 3
    n = len(a['frames'])
    idx = [0, n // 4, n // 2, 3 * n // 4]
    img = Image.new('RGB', (ANCHO * E * 4, 100 * E + 30), (20, 18, 16))
    dr = ImageDraw.Draw(img)
    dr.text((6, 100 * E + 8), nombre, fill=(240, 230, 220))
    for col, fi in enumerate(idx):
        ox = col * ANCHO * E
        dibujar(dr, a, a['frames'][fi], ox, E)
        dr.line([(ox, 0), (ox, 100 * E)], fill=(60, 60, 60))
    seguro = ''.join(ch if ch.isalnum() else '_' for ch in nombre)
    img.save(os.path.join(carpeta, seguro + '.png'))


def dibujar(dr, a, f, ox, E):
    P = lambda x, y: (ox + x * E, y * E)
    pt = {k: (f[2 * i], f[2 * i + 1]) for i, k in enumerate(ORDEN)}
    for pr in a['props']:
        if pr[0] == 'R':
            dr.rectangle([P(pr[1], pr[2]), P(pr[1] + pr[3], pr[2] + pr[4])], fill=(90, 80, 70))
        elif pr[0] == 'L':
            dr.line([P(pr[1], pr[2]), P(pr[3], pr[4])], fill=(150, 140, 130), width=3 * E)
        elif pr[0] == 'C':
            x, y, r = pr[1], pr[2], pr[3]
            dr.ellipse([P(x - r, y - r), P(x + r, y + r)], fill=(200, 190, 150))
        elif pr[0] == 'T':
            for h in ('HA1', 'HA2'):
                dr.line([P(*pt[h]), P(pr[1], pr[2])], fill=(90, 190, 230), width=2 * E)
    if a['suelo']:
        dr.line([P(0, SUELO + 1.5), P(ANCHO, SUELO + 1.5)], fill=(120, 110, 100), width=E)
    lejos, cerca, cuerpo = (150, 90, 50), (255, 140, 60), (255, 160, 90)
    w = 4 * E
    for a1, b1 in (('SH2', 'EL2'), ('EL2', 'HA2'), ('HP2', 'KN2'), ('KN2', 'FT2')):
        dr.line([P(*pt[a1]), P(*pt[b1])], fill=lejos, width=w)
    hx0, hy0 = pt['HIP']; nx0, ny0 = pt['NECK']; cv = f[-1]
    L = math.hypot(nx0 - hx0, ny0 - hy0) or 1
    # Curvatura: punto de control desplazado en perpendicular (c > 0 hacia abajo si el tronco mira a la derecha).
    cx = (hx0 + nx0) / 2 - (ny0 - hy0) / L * cv * 2
    cy = (hy0 + ny0) / 2 + (nx0 - hx0) / L * cv * 2
    puntos = []
    for k in range(11):
        u = k / 10
        puntos.append(P((1 - u) ** 2 * hx0 + 2 * u * (1 - u) * cx + u * u * nx0, (1 - u) ** 2 * hy0 + 2 * u * (1 - u) * cy + u * u * ny0))
    dr.line(puntos, fill=cuerpo, width=w + E)
    for a1, b1 in (('NECK', 'SH1'), ('NECK', 'SH2'), ('HIP', 'HP1'), ('HIP', 'HP2')):
        dr.line([P(*pt[a1]), P(*pt[b1])], fill=cuerpo, width=w)
    for a1, b1 in (('HP1', 'KN1'), ('KN1', 'FT1'), ('SH1', 'EL1'), ('EL1', 'HA1')):
        dr.line([P(*pt[a1]), P(*pt[b1])], fill=cerca, width=w)
    hx, hy = pt['HEAD']
    dr.ellipse([P(hx - 6, hy - 6), P(hx + 6, hy + 6)], fill=cuerpo)


if __name__ == '__main__':
    base = os.path.dirname(os.path.abspath(__file__))
    salida = os.path.join(base, '..', 'app', 'src', 'main', 'assets', 'animaciones.json')
    previas = sys.argv[1] if len(sys.argv) > 1 else None
    if previas:
        os.makedirs(previas, exist_ok=True)
    exportar(salida, previas)
