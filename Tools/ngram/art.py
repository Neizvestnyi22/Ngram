# This is the source code of Ngram for Android.
# It is licensed under GNU GPL v. 3 or later.
"""Draws the frames and the small things for pictures of people.

Everything is made here from curves, no picture of anybody else is used. The picture of a person is a circle of radius 88 in the
middle of a field 240 by 240. `python art.py` writes the vector drawables of the app; `python art.py preview FILE` writes a page
to look at. A shape on the layer "back" is seen only outside the picture.
"""
import math
import random
import sys
from pathlib import Path

PLACE = Path(__file__).resolve().parents[2] / 'TMessagesProj/src/main/res/drawable'
R, C = 88, 120


# affine transforms as (a, b, c, d, e, f): x' = ax + cy + e, y' = bx + dy + f
def mul(m, n):
    return (m[0] * n[0] + m[2] * n[1], m[1] * n[0] + m[3] * n[1], m[0] * n[2] + m[2] * n[3], m[1] * n[2] + m[3] * n[3],
            m[0] * n[4] + m[2] * n[5] + m[4], m[1] * n[4] + m[3] * n[5] + m[5])


def at(x=0, y=0, turn=0, size=1, wide=None):
    t = math.radians(turn)
    w = size if wide is None else wide
    return math.cos(t) * w, math.sin(t) * w, -math.sin(t) * size, math.cos(t) * size, x, y


def move(m, x, y):
    return m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5]


def polar(turn, far):
    """[turn] in degrees from the top, clockwise."""
    t = math.radians(turn - 90)
    return C + math.cos(t) * far, C + math.sin(t) * far


class Path_:
    def __init__(self, *parts):
        self.parts = list(parts)

    def __call__(self, m):
        return Path_(*[(k, [move(m, *p) for p in points]) for k, points in self.parts])

    def __add__(self, other):
        return Path_(*(self.parts + other.parts))

    def text(self):
        return ''.join(k + ' '.join(f'{x:.2f},{y:.2f}' for x, y in points) for k, points in self.parts)


def P(text):
    """A path from words such as `M 0 0 C 1 1 2 2 3 3 Z`, only with capital M L Q C Z."""
    parts, now = [], None
    for word in text.replace(',', ' ').split():
        if word in 'MLQCZ':
            now = (word, [])
            parts.append(now)
        else:
            now[1].append(float(word))
    return Path_(*[(k, list(zip(v[::2], v[1::2]))) for k, v in parts])


def ellipse(x, y, a, b=None):
    b = a if b is None else b
    k = .5523
    return Path_(('M', [(x + a, y)]), ('C', [(x + a, y + b * k), (x + a * k, y + b), (x, y + b)]), ('C', [(x - a * k, y + b), (x - a, y + b * k), (x - a, y)]),
                 ('C', [(x - a, y - b * k), (x - a * k, y - b), (x, y - b)]), ('C', [(x + a * k, y - b), (x + a, y - b * k), (x + a, y)]), ('Z', []))


def arc(a, b, far):
    """A part of a circle round the picture from [a] to [b] degrees."""
    steps = max(1, math.ceil(abs(b - a) / 45))
    step = (b - a) / steps
    k = 4 / 3 * math.tan(math.radians(step) / 4) * far
    parts = [('M', [polar(a, far)])]
    for i in range(steps):
        p, q = a + i * step, a + (i + 1) * step
        (x1, y1), (x2, y2) = polar(p, far), polar(q, far)
        t1, t2 = math.radians(p), math.radians(q)
        parts.append(('C', [(x1 + math.cos(t1) * k, y1 + math.sin(t1) * k), (x2 - math.cos(t2) * k, y2 - math.sin(t2) * k), (x2, y2)]))
    return Path_(*parts)


def smooth(points, closed=False):
    """A soft line through all points."""
    n = len(points)
    get = (lambda i: points[i % n]) if closed else (lambda i: points[min(max(i, 0), n - 1)])
    parts = [('M', [points[0]])]
    for i in range(n if closed else n - 1):
        p0, p1, p2, p3 = get(i - 1), get(i), get(i + 1), get(i + 2)
        parts.append(('C', [(p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6), (p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6), p2]))
    return Path_(*parts, *([('Z', [])] if closed else []))


def ribbon(points, first, last):
    """A line that is thick at the beginning and thin at the end."""
    left, right = [], []
    for i, (x, y) in enumerate(points):
        a, b = points[max(i - 1, 0)], points[min(i + 1, len(points) - 1)]
        dx, dy = b[0] - a[0], b[1] - a[1]
        far = math.hypot(dx, dy) or 1
        w = (first + (last - first) * i / (len(points) - 1)) / 2
        left.append((x - dy / far * w, y + dx / far * w))
        right.append((x + dy / far * w, y - dx / far * w))
    return smooth(left + right[::-1], True)


class G:
    """Two or three colours from one point to another."""
    def __init__(self, a, b, *colors):
        self.a, self.b, self.colors = a, b, colors

    def __call__(self, m):
        return G(move(m, *self.a), move(m, *self.b), *self.colors)


class Art:
    def __init__(self, seed=1):
        self.shapes = []
        self.dice = random.Random(seed)

    def fill(self, path, paint, m=None, light=1.0, back=False):
        if m:
            path = path(m)
            paint = paint(m) if isinstance(paint, G) else paint
        self.shapes.append((path, paint, None, light, back))

    def line(self, path, paint, width, m=None, light=1.0, back=False):
        if m:
            path = path(m)
            width *= math.sqrt(abs(m[0] * m[3] - m[1] * m[2]))
            paint = paint(m) if isinstance(paint, G) else paint
        self.shapes.append((path, paint, width, light, back))


# things that several pictures are made of

PETAL = P('M 0 0 C -7 -4 -9 -13 -4.5 -18.5 C -3 -20 -1.5 -19 0 -16.5 C 1.5 -19 3 -20 4.5 -18.5 C 9 -13 7 -4 0 0 Z')


def blossom(art, x, y, size, turn=0, side=1.0, tones=('#FFF6F9', '#FFC2D6', '#F48DB0'), back=False):
    """Five petals with a notch. [side] below 1 shows it half from the side."""
    whole = mul(at(x, y, turn), (1, 0, 0, side, 0, 0))
    art.fill(ellipse(0, 0, 15), '#7A1F45', mul(whole, at(1, 2.6, 0, size * 1.05)), .16, back)
    for i in range(5):
        m = mul(whole, at(0, 0, i * 72 + art.dice.uniform(-5, 5), size * art.dice.uniform(.94, 1.05)))
        art.fill(PETAL, G((0, 1), (0, -19), tones[2], tones[1], tones[0]), m, back=back)
        art.line(P('M 0 -4 Q 0.5 -8 0 -12.5'), tones[2], .7, m, .55, back)
    for i in range(9):
        t = math.radians(i * 40 + 12)
        far = 5.6 + (i % 3) * 1.5
        art.line(Path_(('M', [(0, 0)]), ('L', [(math.cos(t) * far, math.sin(t) * far)])), '#D7517F', .55, mul(whole, at(0, 0, 0, size)), .8, back)
        art.fill(ellipse(math.cos(t) * far, math.sin(t) * far, 1.05), '#FFD769', mul(whole, at(0, 0, 0, size)), back=back)
    art.fill(ellipse(0, 0, 1.9), '#C93F70', mul(whole, at(0, 0, 0, size)), back=back)


def bud(art, x, y, size, turn, back=False):
    m = at(x, y, turn, size)
    art.fill(P('M 0 2 C -6 -1 -6 -10 0 -14 C 6 -10 6 -1 0 2 Z'), G((0, 2), (0, -14), '#E8729B', '#FFC9DA'), m, back=back)
    art.fill(P('M 0 2 C -1.5 -3 -1 -9 0 -14 C 3 -9 3.5 -3 0 2 Z'), '#FFFFFF', m, .28, back)
    art.fill(P('M 0 4 C -5 2 -4.500 -3 -3.500 -4.500 C -2 -2 2 -2 3.500 -4.500 C 4.500 -3 5 2 0 4 Z'), '#8C3B4E', m, back=back)


LEAF = P('M 0 0 C -8 -5 -9 -17 0 -27 C 9 -17 8 -5 0 0 Z')
HALF = P('M 0 0 C 8 -5 9 -17 0 -27 C 1.5 -17 1 -8 0 0 Z')


def leaf(art, x, y, size, turn, dark, middle, light, back=False, wide=None):
    m = at(x, y, turn, size, wide)
    art.fill(LEAF, G((-6, 0), (6, -26), dark, middle, light), m, back=back)
    art.fill(HALF, dark, m, .3, back)
    art.line(P('M 0 1 Q 0.6 -12 0 -23'), light, .8, m, .75, back)


def star(points, far, near):
    out = []
    for i in range(points * 2):
        t = math.pi * i / points - math.pi / 2
        r = near if i % 2 else far
        out.append((math.cos(t) * r, math.sin(t) * r))
    return Path_(('M', [out[0]]), ('L', out[1:]), ('Z', []))


TWINKLE = P('M 0 -10 C 0.9 -2.4 2.4 -0.9 10 0 C 2.4 0.9 0.9 2.4 0 10 C -0.9 2.4 -2.4 0.9 -10 0 C -2.4 -0.9 -0.9 -2.4 0 -10 Z')


def twinkle(art, x, y, size, color='#FFFFFF', light=1.0, back=False):
    art.fill(TWINKLE, color, at(x, y, 0, size / 10), light, back)


def ring(art, width, *colors, far=R + 1.5, a=(40, 20), b=(200, 220), light=1.0, back=False):
    art.line(ellipse(C, C, far), G(a, b, *colors), width, light=light, back=back)


# the frames

def sakura():
    art = Art(4)
    ring(art, 2.4, '#FFD5E3', '#F29AB9', '#C76A8D')
    way = [polar(t, f) for t, f in ((232, 97), (252, 100), (272, 95), (292, 99), (312, 95), (332, 99), (352, 96), (14, 101), (30, 108))]
    art.fill(ribbon(way, 7.5, 1.8), G((30, 190), (170, 20), '#4F2C31', '#7C4A4A', '#A06A62'))
    art.line(smooth(way[:-1]), '#C99184', 1.1, at(-.8, -1.1), .6)
    for a, b, w in (((292, 98), (283, 118), 2.6), ((332, 98), (342, 117), 2.4), ((254, 99), (244, 112), 2.4)):
        p, q = polar(*a), polar(*b)
        art.fill(ribbon([p, ((p[0] + q[0]) / 2 + 2, (p[1] + q[1]) / 2 - 1), q], w, 1), '#6B3F41')
    bud(art, *polar(343, 116), .8, -8)
    bud(art, *polar(243, 112), .78, -122)
    bud(art, *polar(31, 107), .72, 52)
    bud(art, *polar(18, 103), .55, 0)
    for turn, far, size, lean, side in ((262, 101, .74, 10, .9), (331, 97, .82, 40, .95), (356, 99, .6, 5, .8), (283, 104, .98, 20, 1), (308, 100, 1.24, 0, 1)):
        blossom(art, *polar(turn, far), size, lean, side)
    # a few that have fallen, far from the branch
    for turn, far, size, lean in ((128, 92, .62, 70), (141, 99, .5, 200), (112, 101, .4, 130)):
        art.fill(PETAL, G((0, 0), (0, -19), '#F48DB0', '#FFE1EA'), at(*polar(turn, far), lean, size))
    return art


def laurel():
    art = Art(2)
    ring(art, 1.8, '#FFF0B8', '#D9A33C', '#9A6414', far=R + 1)
    for side in (1, -1):
        stem = [polar(180 - side * t, 100 + 3 * math.sin(math.radians(t))) for t in range(6, 150, 12)]
        art.line(smooth(stem), G((60, 220), (180, 40), '#8B5A12', '#E3B24B'), 1.9)
        for i in range(11):
            t = 14 + i * 12.4
            size = .62 + .36 * math.sin(math.pi * (i + 1.4) / 13)
            x, y = polar(180 - side * t, 100 + 3 * math.sin(math.radians(t)))
            head = 180 - side * t - side * 90
            for lean, part, tones in ((side * 32, .88, ('#7E4E0E', '#C08A2A', '#F0C65F')), (-side * 30, 1, ('#A06B18', '#E2AE42', '#FFEDAE'))):
                leaf(art, x, y, size * part, head + lean, *tones, wide=size * part * .8)
        t = 151
        leaf(art, *polar(180 - side * t, 101), .62, 180 - side * t - side * 90, '#A06B18', '#E2AE42', '#FFEDAE', wide=.5)
    knot = polar(180, 101)
    for side in (1, -1):
        art.fill(P('M 0 0 C 6 -7 17 -8 18 -1 C 18 6 7 6 0 0 Z'), G((0, -6), (18, 5), '#FFE9A6', '#C48A24'), mul(at(*knot), (side, 0, 0, 1, 0, 0)))
        art.fill(P('M 0 0 C 4 4 7 10 12 14 L 6.500 14.500 L 5 18 C 2 13 0 7 0 0 Z'), G((0, 0), (9, 17), '#D79F36', '#8B5A12'), mul(at(*knot), (side, 0, 0, 1, 0, 0)))
    art.fill(ellipse(0, 0, 4.6, 4.2), G((-3, -4), (3, 4), '#FFF3C4', '#B87C1C'), at(*knot))
    return art


MAPLE = P('M 0 14 L 0.7 5 L 7.5 7 L 6.2 3.6 L 14 -1 L 11.4 -2.6 L 13 -8 L 7.7 -6.8 L 6.6 -9 L 2.7 -4.6 L 4.2 -12.5 L 1.8 -11 L 0 -16 L -1.8 -11 L -4.2 -12.5 '
          'L -2.7 -4.6 L -6.6 -9 L -7.7 -6.8 L -13 -8 L -11.4 -2.6 L -14 -1 L -6.2 3.6 L -7.5 7 L -0.7 5 Z')


def maple(art, x, y, size, turn, dark, middle, light):
    m = at(x, y, turn, size)
    art.fill(MAPLE, '#3A1405', mul(at(1.2, 2.4), m), .18)
    art.fill(MAPLE, G((-10, 12), (9, -14), dark, middle, light), m)
    for x2, y2 in ((0, -12), (9, -5.4), (-9, -5.4), (8, 1.6), (-8, 1.6)):
        art.line(Path_(('M', [(0, 5)]), ('L', [(x2, y2)])), light, .55, m, .8)
    art.line(P('M 0 5 Q 0.4 10 2 15.5'), dark, 1.1, m)


def autumn():
    art = Art(6)
    ring(art, 2.2, '#FFC46B', '#D9682B', '#7E2A14')
    red, orange, gold = ('#8E1F14', '#D2432A', '#FF8E5E'), ('#B3460D', '#EE7F22', '#FFC062'), ('#B97A0E', '#F0B02D', '#FFE38C')
    for turn, far, size, tones in ((92, 97, .62, gold), (222, 98, .66, gold), (206, 100, .6, red)):
        leaf(art, *polar(turn, far), size, turn + 70, *tones)
    for turn, far, size, lean, tones in ((106, 100, .84, 30, orange), (208, 101, .8, 190, orange), (122, 103, 1.06, 95, red), (189, 101, 1.0, 150, gold), (138, 99, .92, 60, gold),
                                         (171, 103, 1.12, 205, red), (154, 103, 1.3, 165, orange)):
        maple(art, *polar(turn, far), size, lean, *tones)
    for turn, far, size in ((144, 114, 1), (164, 88, .9), (150, 87, .8)):
        x, y = polar(turn, far)
        art.fill(ellipse(0, 0, 4), G((-3, -4), (3, 4), '#FF7A5C', '#A81C1C'), at(x, y, 0, size))
        art.fill(ellipse(-1.2, -1.5, 1.1), '#FFFFFF', at(x, y, 0, size), .7)
    maple(art, *polar(318, 98), .66, -40, *orange)
    maple(art, *polar(334, 106), .42, 20, *gold)
    return art


def fir(art, x, y, turn, long, tones, snow=True, back=False):
    """A branch of a fir, needles on both sides."""
    m = at(x, y, turn)
    art.line(P(f'M 0 0 Q 2 {-long / 2} 0 {-long}'), '#5B3A26', 1.7, m, back=back)
    many = int(long / 2.1)
    for side in (-1, 1):
        for i in range(many):
            far = long * (i + .6) / many
            size = (11.5 - 7 * i / many) * art.dice.uniform(.88, 1.08)
            lean = 43 - 14 * i / many
            t = math.radians(lean)
            bend = 2 * far / long * (1 - far / long) * 2
            art.line(Path_(('M', [(bend, -far)]), ('L', [(bend + side * math.sin(t) * size, -far - math.cos(t) * size)])), tones[(i + (side > 0)) % len(tones)], 1.35, m, back=back)
    if snow:
        for i in range(4):
            far = long * (.24 + i * .2)
            art.fill(P('M -6 1 C -6 -3 -2 -4 0 -3 C 3 -5 7 -3 6 1 C 4 3 -4 3 -6 1 Z'), G((0, -4), (0, 3), '#FFFFFF', '#CFE4F7'), mul(m, at(-1, -far, -turn + art.dice.uniform(-12, 12), .62 - i * .07)), .96, back)


def snowflake(art, x, y, size, turn=0, light=1.0):
    m = at(x, y, turn, size)
    for i in range(6):
        k = mul(m, at(0, 0, i * 60))
        art.line(P('M 0 0 L 0 -10 M 0 -4.200 L 2.800 -7 M 0 -4.200 L -2.800 -7 M 0 -7.200 L 1.800 -9.200 M 0 -7.200 L -1.800 -9.200'), '#FFFFFF', 1.15, k, light)


def winter():
    art = Art(9)
    ring(art, 2.6, '#F4FBFF', '#A9D3F2', '#5B93C9')
    green = ('#1E5B45', '#2C7A5A', '#3F9A70')
    for turn, far, lean, long in ((214, 99, 268, 34), (146, 99, 92, 34), (200, 103, 246, 31), (160, 103, 114, 31), (196, 97, 292, 28), (164, 97, 68, 28), (188, 106, 214, 19), (172, 106, 146, 19)):
        fir(art, *polar(turn, far), lean, long, green)
    for turn, far, size in ((190, 99, 1.25), (170, 99, 1.18), (180, 107, 1.32), (180, 93, 1)):
        x, y = polar(turn, far)
        art.fill(ellipse(.8, 1.6, 5), '#0E2B22', at(x, y, 0, size), .3)
        art.fill(ellipse(0, 0, 5), G((-3, -5), (3, 5), '#FF8573', '#D42A35', '#8E1022'), at(x, y, 0, size))
        art.fill(ellipse(-1.6, -1.9, 1.4, 1.1), '#FFFFFF', at(x, y, 0, size), .85)
    snowflake(art, *polar(322, 101), 1.3, 10)
    snowflake(art, *polar(339, 109), .7, 25, .9)
    snowflake(art, *polar(305, 107), .62, 0, .85)
    snowflake(art, *polar(48, 103), .85, 20, .95)
    return art


def space():
    art = Art(12)
    ring(art, 2.2, '#C9B8FF', '#6C58D9', '#27206B')
    orbit = at(C, C, -24)
    way = ellipse(0, 0, 114, 34)(orbit)
    art.line(way, G((10, 170), (230, 70), '#8E7BFF', '#E9DFFF', '#8E7BFF'), 1.3, light=.95, back=True)
    # the near half of the way passes over the picture's lower edge
    near = P('M 114 0 C 114 18.8 63 34 0 34 C -63 34 -114 18.8 -114 0')
    art.line(near, G((-114, 0), (114, 0), '#8E7BFF', '#F4EEFF', '#8E7BFF'), 1.6, orbit)
    x, y = polar(47, 103)
    tilt = at(x, y, -24)
    art.line(P('M -29 0 C -29 -8 29 -8 29 0'), G((-29, 0), (29, 0), '#FFE3B0', '#C98A54'), 4.4, tilt)
    art.fill(ellipse(0, 0, 18), G((-11, -13), (12, 14), '#FFE7BE', '#F2A65E', '#A4485A'), tilt)
    for h, w, light in ((-7, 16.5, .3), (1, 17.9, .26), (8, 16, .24)):
        art.line(Path_(('M', [(-w, h)]), ('Q', [(0, h + 4.5), (w, h)])), '#8C3B4C', 2.3, tilt, light)
    art.fill(P('M 9 -15.600 A'.replace(' A', ' C 24 -6 21 15 3 17.700 C 15 9 17 -5 9 -15.600 Z')), '#4B1D4B', tilt, .34)
    art.line(P('M -29 0 C -29 9 29 9 29 0'), G((-29, 0), (29, 0), '#FFF1D2', '#E0A066', '#8F5560'), 4.4, tilt)
    x, y = move(orbit, -84, 23)
    art.fill(ellipse(0, 0, 8.5), G((-5, -6), (6, 7), '#E8F7FF', '#79C3EE', '#285C9E'), at(x, y))
    art.fill(ellipse(-2.6, -3, 2.3, 1.6), '#FFFFFF', at(x, y), .75)
    for turn, far, size, light in ((318, 101, 7, 1), (300, 108, 3.6, .9), (333, 111, 3.2, .8), (143, 104, 5.4, .95), (160, 110, 3, .8), (84, 113, 3, .7)):
        twinkle(art, *polar(turn, far), size, '#FFF6D8', light)
    return art


def sea():
    art = Art(3)
    ring(art, 2.4, '#CDF6FF', '#39B4DE', '#0B5C94')

    def wave(turn, size, tones, side=1):
        x, y = polar(turn, 89)
        m = mul(at(x, y, turn), (side * size, 0, 0, size, 0, 0))
        # a crest that curls forward, its hollow is dark and the edge is of foam
        art.fill(P('M -34 7 C -24 6 -19 -14 -3 -22 C 10 -28 25 -20 24 -9 C 23 -2 14 -1 12 -7 C 10 2 18 7 32 7 C 20 13 -20 13 -34 7 Z'), G((-10, -24), (4, 11), *tones), m)
        art.fill(P('M -14 6 C -8 -6 -1 -15 9 -16 C 3 -9 4 2 14 6.500 C 6 9 -6 9 -14 6 Z'), tones[2], m, .55)
        art.line(P('M -26 3 C -19 -2 -15 -15 -3 -20.500 C 9 -26 22.500 -19 22.500 -9.500 C 22 -4.500 15 -3 13 -8'), '#FFFFFF', 2.5, m, .95)
        for a, b, r in ((26, -17, 1.8), (30, -9, 1.3), (19, -26, 1.4), (10, -29, 1)):
            art.fill(ellipse(a, b, r), '#FFFFFF', m, .92)

    deep, mid, light = ('#4FC6E8', '#1C86BE', '#0D4F88'), ('#7FE0F3', '#2DA3D4', '#12639F'), ('#B3F1FA', '#4DC1E2', '#1B7BB4')
    wave(236, .72, deep)
    wave(118, .66, deep, -1)
    wave(213, .95, mid)
    wave(140, .84, mid, -1)
    wave(178, 1.22, light)
    for turn, far, size, l in ((262, 103, 5, .95), (273, 96, 3, .9), (256, 111, 2.6, .8), (96, 101, 4.2, .95), (85, 107, 2.6, .8), (283, 105, 2, .7)):
        x, y = polar(turn, far)
        art.line(ellipse(0, 0, size), '#E9FBFF', 1.1, at(x, y), l)
        art.fill(ellipse(0, 0, size), '#8EE1F5', at(x, y), .28)
        art.fill(ellipse(-size * .35, -size * .38, size * .24), '#FFFFFF', at(x, y))
    x, y = polar(38, 97)
    points = [(math.cos(math.radians(i * 36 - 90)) * (13 if i % 2 == 0 else 6.2), math.sin(math.radians(i * 36 - 90)) * (13 if i % 2 == 0 else 6.2)) for i in range(10)]
    art.fill(smooth(points, True), '#5E1F16', at(x + 1, y + 2, 14), .2)
    art.fill(smooth(points, True), G((-9, -11), (8, 12), '#FFC58A', '#F47B4E', '#BF3E35'), at(x, y, 14))
    for i in range(5):
        t = math.radians(i * 72 - 90)
        for far in (2.6, 5.6, 8.4):
            art.fill(ellipse(math.cos(t) * far, math.sin(t) * far, 1.05 - far * .05), '#FFE8CF', at(x, y, 14), .9)
    return art


def cat():
    art = Art(5)
    ring(art, 3, '#FFE2C0', '#EFA35D', '#B5622B')
    for side in (-1, 1):
        m = mul(at(*polar(side * 35, 85), side * 31), (side, 0, 0, 1, 0, 0))
        art.fill(P('M -30 14 C -27 -8 -17 -26 5 -38 C 9 -40 12 -38 13 -34 C 19 -17 24 -4 26 14 Z'), G((-10, -32), (8, 14), '#F9B871', '#E08A42', '#B5622B'), m, back=True)
        art.fill(P('M -18 14 C -16 -3 -9 -17 5 -27 C 11 -14 15 -3 16 14 Z'), G((0, -26), (0, 12), '#FFC4C2', '#EE8E95'), m, back=True)
        for a in (-13, -8, -3):
            art.line(Path_(('M', [(a, 12)]), ('Q', [(a + 2, -1), (a + 9, -9 - a * .3)])), '#FFF3E6', 2.2, m, .9, back=True)
        for a, b in ((-23, -3), (-17, -14)):
            art.line(Path_(('M', [(a, b)]), ('L', [(a + 9, b - 1.5)])), '#A8541F', 2.2, m, .55, back=True)
    tail = [polar(t, f) for t, f in ((160, 82), (148, 97), (132, 105), (116, 105), (101, 101), (90, 104), (84, 113))]
    art.fill(ribbon(tail, 17, 14), '#6B3210', at(1.4, 2.4), .22)
    art.fill(ribbon(tail, 17, 13), G((200, 60), (150, 220), '#FFC98D', '#EC9A50', '#C06E30'))
    for i, (turn, far) in enumerate(((141, 101), (127, 105.5), (113, 104.5))):
        m = at(*polar(turn, far), turn)
        art.fill(P('M -2.600 -7.800 C 0.500 -3 0.500 3 -2.600 7.800 L 2.400 7.600 C 5 3 5 -3 2.400 -7.600 Z'), '#A8541F', m, .6)
    x, y = polar(84, 112)
    art.fill(ellipse(0, 0, 7.8, 7.2), G((-4, -6), (5, 7), '#FFFFFF', '#F4DCC6'), at(x, y))
    for turn in (205, 230):
        x, y = polar(turn, 88)
        m = at(x, y, turn - 180)
        art.fill(P('M -13 -6 C -13 -16 13 -16 13 -6 C 14 7 8 13 0 13 C -8 13 -14 7 -13 -6 Z'), '#6B3210', mul(at(1, 2.6), m), .22)
        art.fill(P('M -13 -6 C -13 -16 13 -16 13 -6 C 14 7 8 13 0 13 C -8 13 -14 7 -13 -6 Z'), G((-6, -12), (6, 13), '#FFFFFF', '#FBE6D2', '#E9BE98'), m)
        for a in (-4.5, 4.5):
            art.line(Path_(('M', [(a, 12)]), ('L', [(a, 5.5)])), '#B98560', 1.5, m, .85)
    return art


def music():
    art = Art(8)
    ring(art, 2, '#CFE0FF', '#5C7BE8', '#2A2F86')
    # the band goes over the head, the cups lie on the sides
    art.line(arc(-78, 78, 103), G((20, 20), (220, 90), '#3B3F52', '#1E2030'), 11.5)
    art.line(arc(-74, 74, 105.6), G((40, 10), (200, 60), '#8F97B5', '#5B6180', '#3B3F52'), 2.4, light=.95)
    art.line(arc(-40, 40, 99), G((60, 20), (180, 20), '#5C7BE8', '#8FA8FF', '#5C7BE8'), 4.2)
    for side in (-1, 1):
        x, y = polar(side * 90, 95)
        m = mul(at(x, y, side * 3), (side, 0, 0, 1, 0, 0))
        art.fill(P('M -5 -33 C 3 -37 10 -34 10 -26 L 10 26 C 10 34 3 37 -5 33 Z'), G((-5, 0), (10, 0), '#14151F', '#34384C'), m)
        art.fill(P('M 6 -27 C 17 -30 24 -22 24 0 C 24 22 17 30 6 27 Z'), G((8, -26), (20, 28), '#8FA8FF', '#4B66D8', '#28307F'), m)
        art.fill(ellipse(15.5, 0, 5, 14), G((12, -12), (18, 14), '#D9E3FF', '#7F96F2'), m, .9)
        art.line(P('M 9 -24 C 16 -25 20 -18 21 -6'), '#FFFFFF', 1.6, m, .6)

    def note(turn, far, size, lean, tones, double=False):
        m = at(*polar(turn, far), lean, size)
        art.fill(ellipse(-4, 8, 4.6, 3.5), G((-8, 4), (0, 12), *tones), m)
        if double:
            art.fill(ellipse(9, 5.5, 4.6, 3.5), G((5, 2), (13, 9), *tones), m)
            art.fill(P('M -1.600 8 L -1.600 -9 L 13.600 -12.500 L 13.600 5 L 11.400 5 L 11.400 -6.500 L 0.600 -4 L 0.600 8 Z'), G((0, -12), (0, 8), *tones), m)
        else:
            art.fill(P('M -1.600 8 L -1.600 -11 L 0.600 -11 C 1.500 -6 7.500 -5.500 6.500 1 C 5 -2 3 -2.500 0.600 -3 L 0.600 8 Z'), G((0, -11), (0, 8), *tones), m)

    note(146, 104, 1.15, 12, ('#FF9CCB', '#D94A93'), True)
    note(162, 111, .74, -10, ('#FFD98A', '#EE9A2E'))
    note(219, 103, .95, -14, ('#8FE3FF', '#2D9FD8'))
    return art


def royal():
    art = Art(7)
    ring(art, 5.6, '#FFF1B5', '#D59A2C', '#8A5510', far=R + 2.6)
    ring(art, 1.3, '#A86C18', '#FFE9A0', '#7A480C', far=R + 2.6, light=.9)
    for turn in (90, 135, 180, 225, 270):
        x, y = polar(turn, R + 2.6)
        gem(art, x, y, .62 if turn != 180 else .95, turn, *(('#FF9BA8', '#D11F45', '#6D0A26') if turn % 90 == 0 else ('#A8C8FF', '#2F62D9', '#152C7A')))
    m = at(C, 30, 0, .96)
    art.fill(ellipse(0, 11, 37, 7), '#3A1E02', m, .25)
    # the inside of the crown is seen behind its front
    art.fill(P('M -36 6 C -36 -1 36 -1 36 6 C 36 13 -36 13 -36 6 Z'), '#7A480C', m)
    art.fill(P('M -36 7 L -42 -19 L -23 -5 L -13 -24 L 0 -7 L 13 -24 L 23 -5 L 42 -19 L 36 7 C 22 14 -22 14 -36 7 Z'), G((-30, -20), (28, 14), '#FFF0AE', '#EDB43E', '#A96A14'), m)
    art.fill(P('M 0 -7 L 13 -24 L 23 -5 L 42 -19 L 36 7 C 26 11.500 12 12.500 0 12.500 Z'), '#8A5510', m, .2)
    for a, b, r in ((-42, -20, 3.6), (-13, -25, 4), (13, -25, 4), (42, -20, 3.6)):
        art.fill(ellipse(a, b, r), G((a - 3, b - 3), (a + 3, b + 3), '#FFF7D6', '#D9982A'), m)
    art.line(P('M -36.500 4.500 C -22 11.500 22 11.500 36.500 4.500'), '#FFF4C6', 1.4, m, .95)
    art.line(P('M -35 8.500 C -22 15 22 15 35 8.500'), '#8A5510', 1.6, m, .8)
    gem(art, C, 31, 1.08, 0, '#FF9BA8', '#D11F45', '#6D0A26')
    for side in (-1, 1):
        gem(art, C + side * 18.7, 29.5, .75, 0, '#A9F0D0', '#1FA872', '#0A4F3A')
    twinkle(art, 84, 16, 6)
    twinkle(art, 161, 26, 3.6)
    return art


def gem(art, x, y, size, turn, light, middle, dark):
    m = at(x, y, turn, size)
    art.fill(P('M 0 -8.500 L 7 -4 L 7 4 L 0 8.500 L -7 4 L -7 -4 Z'), '#7A480C', at(x, y, turn, size * 1.2), .9)
    art.fill(P('M 0 -8.500 L 7 -4 L 7 4 L 0 8.500 L -7 4 L -7 -4 Z'), G((-5, -7), (5, 8), light, middle, dark), m)
    art.fill(P('M 0 -8.500 L 7 -4 L 3.500 -2 L -3.500 -2 L -7 -4 Z'), '#FFFFFF', m, .5)
    art.fill(P('M 3.500 -2 L 7 -4 L 7 4 L 3.500 2.500 Z'), dark, m, .4)


def flame():
    art = Art(11)
    ring(art, 2.6, '#FFD26B', '#F2622A', '#8E1414')

    def tongue(turn, size, lean, layer):
        x, y = polar(turn, 86)
        m = mul(at(x, y, turn * 0 + lean), at(0, 0, 0, size))
        body = P('M 0 10 C -15 10 -17 -4 -11 -14 C -8 -19 -7 -24 -8 -31 C 1 -27 4 -20 4 -14 C 7 -16 8 -19 8 -22 C 15 -13 17 10 0 10 Z')
        tones = (('#C81E1E', '#F2501F', '#FF8A2A'), ('#F2622A', '#FF9A2E', '#FFC94A'), ('#FFB63A', '#FFE07A', '#FFF7CF'))[layer]
        art.fill(body, G((0, 10), (0, -30), *tones[::-1]) if layer < 2 else G((0, 10), (0, -24), '#FFFBE0', '#FFE07A', '#FFB63A'), m)

    # every flame rises, those on the sides are smaller
    turns = [(96, .62), (111, .84), (127, 1.02), (144, 1.12), (161, 1.2), (180, 1.26), (199, 1.2), (216, 1.12), (233, 1.02), (249, .84), (264, .62)]
    for layer, part, low in ((0, 1.2, 0), (1, .84, 3), (2, .48, 5)):
        for i, (turn, size) in enumerate(turns):
            x, y = polar(turn, 99 - low)
            size2 = size * part * (1 + .1 * math.sin(i * 2.3 + layer))
            m = at(x, y + low, (turn - 180) * -.16 + 5 * math.sin(i * 1.7 + layer), size2)
            body = P('M 0 12 C -15 11 -17 -4 -10 -14 C -7 -19 -6 -24 -8 -32 C 2 -27 5 -20 4 -13 C 7 -15 8 -18 8 -22 C 16 -12 16 11 0 12 Z')
            tones = (('#FF8A2A', '#EE4A1E', '#B4161C'), ('#FFD65A', '#FF9A2E', '#F2622A'), ('#FFFDEB', '#FFEFA6', '#FFC94A'))[layer]
            art.fill(body, G((0, 11), (0, -30), *tones), m)
    for turn, far, size in ((70, 101, 2), (60, 108, 1.4), (286, 104, 2.2), (298, 99, 1.3), (312, 106, 1.1), (45, 100, 1)):
        art.fill(ellipse(0, 0, size), '#FFC24A', at(*polar(turn, far)), .95)
    return art


def tech():
    art = Art(13)
    ring(art, 1.5, '#7DF3FF', '#3A7BFF', '#B23CFF', far=R + 1)
    art.line(arc(-62, 38, 97), G((40, 20), (210, 60), '#7DF3FF', '#2D8CFF'), 6)
    art.line(arc(-62, 38, 97), '#FFFFFF', 1.1, light=.6)
    art.line(arc(150, 236, 97), G((190, 200), (20, 190), '#FF5BD0', '#9A3CFF'), 6)
    art.line(arc(150, 236, 97), '#FFFFFF', 1.1, light=.55)
    art.line(arc(48, 60, 97), '#7DF3FF', 6)
    art.line(arc(66, 71, 97), '#7DF3FF', 6, light=.7)
    art.line(arc(246, 256, 97), '#9A3CFF', 6)
    art.line(arc(-96, 84, 105.5), G((20, 60), (220, 60), '#2D8CFF', '#7DF3FF'), 1.2, light=.8)
    art.line(arc(120, 214, 105.5), G((200, 180), (40, 200), '#FF5BD0', '#9A3CFF'), 1.2, light=.8)
    for turn in range(84, 121, 4):
        art.line(Path_(('M', [polar(turn, 94)]), ('L', [polar(turn, 101 if turn % 3 else 105)])), '#A9C8FF', 1.4, light=.9)
    for turn, far, tone in ((-96, 105.5, '#7DF3FF'), (84, 105.5, '#7DF3FF'), (120, 105.5, '#FF5BD0'), (214, 105.5, '#C77DFF')):
        art.fill(ellipse(*polar(turn, far), 3), tone)
        art.fill(ellipse(*polar(turn, far), 1.2), '#FFFFFF')
    for turn, tone in ((-12, '#7DF3FF'), (193, '#FF5BD0')):
        m = at(*polar(turn, 109), turn if turn < 90 else turn)
        art.fill(P('M -15 3 L -11 -3 L 11 -3 L 15 3 Z'), G((-15, 0), (15, 0), tone, '#FFFFFF', tone), m)
    return art


def night():
    art = Art(14)
    ring(art, 2, '#E3E8FF', '#6E7FD6', '#2A2F72')
    # the moon holds the picture from the left
    turns = [190 + i * 9 for i in range(19)]
    outer = [polar(t, 88 + 27 * math.sin(math.pi * (t - 190) / 162) ** .8) for t in turns]
    inner = arc(352, 190, 87.5)
    body = Path_(*smooth(outer).parts, *[('L', v) if k == 'M' else (k, v) for k, v in inner.parts], ('Z', []))
    art.fill(body, G((20, 40), (90, 210), '#FFF9DC', '#FBDD8C', '#D99B45'))
    for turn, far, a, b in ((262, 101, 5, 3.6), (287, 101.5, 3.4, 2.6), (241, 101.5, 3, 2.4), (305, 102, 2.2, 1.8)):
        art.fill(ellipse(0, 0, a, b), '#C98A3C', at(*polar(turn, far), turn - 90), .42)
        art.fill(ellipse(.7, .8, a * .78, b * .74), '#F1C672', at(*polar(turn, far), turn - 90), .75)

    def cloud(turn, far, size, tones):
        x, y = polar(turn, far)
        m = at(x, y, 0, size)
        body = P('M -26 9 C -35 9 -35 -4 -25 -4 C -26 -15 -11 -19 -5 -11 C 1 -21 18 -18 18 -6 C 29 -8 32 9 21 9 Z')
        art.fill(body, '#10163F', mul(at(1, 3), m), .2)
        art.fill(body, G((0, -17), (0, 10), *tones), m)
        art.line(P('M -23 -3 C -23 -13 -12 -16 -6 -9 M -3 -11 C 2 -18 14 -16 16 -7'), '#FFFFFF', 1.6, m, .8)

    cloud(206, 99, .8, ('#C6CFF6', '#8F9CE0'))
    cloud(224, 101, 1.12, ('#F5F7FF', '#B5C0F2'))
    cloud(139, 101, .92, ('#F5F7FF', '#A7B3EC'))
    cloud(125, 107, .56, ('#D5DCFB', '#97A5E6'))
    for turn, far, size, light in ((36, 101, 8, 1), (52, 108, 4, .9), (21, 109, 4.4, .95), (68, 100, 3, .8), (9, 101, 2.8, .8)):
        twinkle(art, *polar(turn, far), size, '#FFF3C8', light)
    return art


def meadow():
    art = Art(15)
    ring(art, 2.2, '#DDF3B8', '#7DBB57', '#2F6B35')
    greens = (('#1F5B33', '#3F8E48', '#8CCB6A'), ('#2C7240', '#5CAB55', '#B4E08A'))
    for i, turn in enumerate(range(128, 238, 9)):
        lean = (turn - 180) * .75
        leaf(art, *polar(turn, 91), art.dice.uniform(.8, 1.12), turn + art.dice.uniform(-34, 34), *greens[i % 2], wide=.62)
    for turn, lean in ((120, 78), (112, 60), (243, 290), (251, 306)):
        leaf(art, *polar(turn, 95), .84, lean, *greens[turn % 2], wide=.62)

    def daisy(turn, far, size, lean, tones, heart, many=13):
        m = at(*polar(turn, far), lean, size)
        art.fill(ellipse(1, 2.6, 13), '#12351B', m, .22)
        for i in range(many):
            art.fill(P('M 0 0 C -3.600 -4 -3.400 -13 0 -14.600 C 3.400 -13 3.600 -4 0 0 Z'), G((0, 0), (0, -14), *tones), mul(m, at(0, 0, i * 360 / many, art.dice.uniform(.93, 1.05))))
        art.fill(ellipse(0, 0, 4.7), G((-3, -4), (3, 4), *heart), m)
        for i in range(7):
            t = i * 2.4
            art.fill(ellipse(math.cos(t) * (i * .5), math.sin(t) * (i * .5), .55), '#9A5A0A', m, .6)

    white, yellow = ('#C9D6EE', '#FFFFFF'), ('#FFE27A', '#E39A1C')
    daisy(226, 101, .78, 10, ('#6D8BEA', '#B9CBFF'), yellow)
    daisy(133, 102, .84, 0, ('#FF8FA8', '#FFD5DD'), yellow)
    daisy(207, 101, 1.1, 0, white, yellow, 15)
    daisy(152, 102, 1.02, 20, white, yellow, 14)
    daisy(179, 103, 1.24, 8, ('#FFB22E', '#FFE48A'), ('#A8652A', '#5A2E10'), 16)
    daisy(191, 113, .5, 0, ('#6D8BEA', '#B9CBFF'), yellow, 10)
    daisy(166, 113, .52, 0, ('#FF8FA8', '#FFD5DD'), yellow, 10)
    # one that flies
    x, y = polar(40, 100)
    for side in (-1, 1):
        m = mul(at(x, y, 24), (side, 0, 0, 1, 0, 0))
        art.fill(P('M 0.800 0 C 3 -13 17 -17 17.500 -9 C 18 -2 8 1.500 0.800 0 Z'), G((2, 0), (17, -13), '#F08A24', '#FFD27A'), m)
        art.fill(P('M 0.800 0.500 C 7 0 14 4 12 9.500 C 9.500 14 2.500 8 0.800 0.500 Z'), G((2, 0), (12, 11), '#E0701A', '#FFBE5C'), m)
        art.line(P('M 0.800 0 C 3 -13 17 -17 17.500 -9 C 18 -2 8 1.500 0.800 0 Z'), '#6B2E0B', .9, m, .75)
        art.line(P('M 0.300 -5 Q 1.800 -10 4.600 -11.500'), '#4A2410', .7, m)
    art.line(P('M 0 -5 L 0 7'), '#4A2410', 2, at(x, y, 24))
    return art


def rose(art, x, y, size, turn, dark, middle, light):
    m = at(x, y, turn, size)
    art.fill(ellipse(1.2, 3, 14.5), '#2A0610', m, .22)
    for i in range(5):
        k = mul(m, at(0, 0, i * 72 + 20))
        art.fill(P('M 0 2 C -12 0 -13 -13 -5 -15.500 C -2 -16.500 2 -16.500 5 -15.500 C 13 -13 12 0 0 2 Z'), G((0, 0), (0, -16), dark, middle, light), k)
        art.line(P('M -9 -12 C -5 -16.500 5 -16.500 9 -12'), light, .9, k, .8)
    for i in range(4):
        k = mul(m, at(0, 0, i * 90 + 50, .7))
        art.fill(P('M 0 2 C -12 0 -13 -13 -5 -15.500 C -2 -16.500 2 -16.500 5 -15.500 C 13 -13 12 0 0 2 Z'), G((0, 0), (0, -16), dark, middle, light), k)
    art.fill(ellipse(0, 0, 6.2), G((-4, -5), (4, 5), middle, dark), m)
    art.line(P('M -4 1 C -5 -5 4 -6 4 -0.500 C 4 4 -2 4 -2 0.500 C -2 -2 1.500 -2 1.500 0'), light, 1.2, m, .9)


def roses():
    art = Art(16)
    ring(art, 2.2, '#FFD0D6', '#C94A63', '#5E1226')
    green = ('#17452C', '#2F7A45', '#79BE72')
    vine = [polar(t, f) for t, f in ((58, 98), (76, 101), (94, 97), (112, 101), (130, 97), (150, 100), (168, 97))]
    art.fill(ribbon(vine, 1.8, 4.4), G((210, 80), (130, 220), '#5BA35F', '#235C38'))
    for turn, lean, size in ((62, 40, .72), (74, 128, .7), (86, 58, .82), (98, 150, .78), (108, 70, .9), (126, 172, .8), (141, 100, 1), (170, 222, .96), (178, 250, .8), (157, 128, 1.06)):
        leaf(art, *polar(turn, 100), size, lean, *green, wide=size * .85)
    red, wine = ('#7A0C22', '#C71F3D', '#FF7A86'), ('#8E2147', '#E0527E', '#FFB6C8')
    rose(art, *polar(118, 101), .74, 0, *wine)
    rose(art, *polar(165, 101), .82, 40, *wine)
    rose(art, *polar(141, 100), 1.3, 12, *red)
    bud(art, *polar(82, 101), .92, 50)
    bud(art, *polar(56, 97), .66, 20)
    for turn, far, lean, size in ((286, 99, 60, .6), (300, 104, 140, .44)):
        art.fill(PETAL, G((0, 0), (0, -19), '#A91533', '#FF7A86'), at(*polar(turn, far), lean, size))
    return art


def wings():
    art = Art(17)
    ring(art, 2.4, '#FFFFFF', '#CFDDF7', '#8FA6D6')
    for side in (-1, 1):
        m = mul((side, 0, 0, 1, C, C), at(83, 30, 0, .66))
        # long feathers are below, the short ones cover where they begin
        for row, (many, long, wide, start, step, tones) in enumerate(((7, 62, 8.4, 10, 12.5, ('#9FB4E0', '#D7E2FA', '#FFFFFF')), (6, 43, 7.6, 8, 13.5, ('#B4C5EA', '#E6EDFC', '#FFFFFF')), (5, 27, 7, 4, 16, ('#C6D3F1', '#F2F6FF', '#FFFFFF')))):
            for i in range(many):
                turn = start + i * step
                size = long * (1 - .055 * abs(i - 1.5)) / 40
                k = mul(m, at(-row * 1.5, 6 - i * 4.4 - row * 2, 118 - turn * .98, size, wide / 7))
                art.fill(P('M 0 2 C -7 -6 -7.500 -27 -1 -40 C 6 -32 8 -10 0 2 Z'), G((-4, 0), (4, -40), *tones), k)
                art.line(P('M 0 0 Q 1 -18 -0.600 -35'), '#8FA6D6', .8, k, .5)
    art.line(ellipse(C, 15, 27, 6.5), G((93, 10), (147, 22), '#FFF6CF', '#F0BE4A', '#FFE9A0'), 4)
    art.line(ellipse(C, 14.4, 26, 5.7), '#FFFFFF', 1, light=.75)
    return art


def rainbow():
    art = Art(18)
    ring(art, 1.8, '#FFFFFF', '#CFE3FF', '#8FB3E8')
    for i, tone in enumerate(('#FF6B6B', '#FFA24D', '#FFD84D', '#62CF7A', '#4DB3F2', '#8E7BF0')):
        art.line(arc(-66, 66, 114 - i * 3.7), tone, 3.9)
    art.line(arc(-64, 36, 114.8), '#FFFFFF', 1, light=.5)

    def cloud(x, y, size, side=1):
        m = mul(at(x, y), (side * size, 0, 0, size, 0, 0))
        body = P('M -26 11 C -37 11 -37 -4 -26 -5 C -27 -17 -11 -21 -5 -12 C 1 -23 19 -19 19 -7 C 31 -9 33 11 21 11 Z')
        art.fill(body, '#1C2F5E', mul(at(1, 3), m), .18)
        art.fill(body, G((0, -19), (0, 12), '#FFFFFF', '#F3F7FF', '#BFD2F3'), m)
        art.line(P('M -4 -11 C 1 -20 15 -17 17 -7'), '#FFFFFF', 1.6, m)
        art.line(P('M -22 6 C -14 9 8 9 18 6'), '#A9C0EA', 1.5, m, .55)

    cloud(*polar(-74, 94), .86)
    cloud(*polar(-92, 102), .5)
    cloud(*polar(74, 94), .86, -1)
    cloud(*polar(92, 102), .5, -1)
    x, y = polar(214, 98)
    for turn, far, size in ((214, 98, 5), (224, 105, 3), (146, 100, 4), (135, 106, 2.6)):
        twinkle(art, *polar(turn, far), size, '#FFF1B0')
    return art


def monstera(art, x, y, size, turn, tones, back=False):
    m = at(x, y, turn, size)
    # a wide leaf with cuts that go towards the middle
    half = 'M 0 4 C 6 2 13 3 15.500 -1 L 7 -5.500 L 18 -6 C 20.500 -10 20.500 -13 19.500 -16 L 8 -12.500 L 17.500 -20.500 C 16.500 -25 14.500 -28 12 -30 L 5.500 -20 L 8 -33 C 5.500 -36 2.500 -39 0 -41 Z'
    for side in (-1, 1):
        k = mul(m, (side, 0, 0, 1, 0, 0))
        art.fill(P(half), G((0, 0), (17, -30), *(tones if side > 0 else (tones[0], tones[0], tones[1]))), k, back=back)
        for a, b in ((14, -2.5), (17.5, -10.5), (16, -22.5), (9.5, -28)):
            art.line(Path_(('M', [(0, b * .82 + 2)]), ('L', [(a * .8, b)])), tones[2], .7, k, .6, back)
    art.line(P('M 0 12 Q 0.800 -14 0 -38'), tones[2], 1.3, m, .9, back)


def tropic():
    art = Art(19)
    ring(art, 2.2, '#CFF5D0', '#3FAE7A', '#0F5C4A')
    deep, fresh = ('#0B4A3A', '#1C7A56', '#5BC48A'), ('#136148', '#2E9C66', '#8FE0A0')
    for turn, far, size, lean, tones in ((284, 92, .92, 290, deep), (322, 92, .88, 336, deep), (268, 93, .7, 250, fresh), (303, 91, 1.02, 316, fresh), (341, 94, .6, 12, fresh)):
        monstera(art, *polar(turn, far), size, lean, tones)

    def hibiscus(turn, far, size, lean, tones):
        m = at(*polar(turn, far), lean, size)
        art.fill(ellipse(1.4, 3, 18), '#3A0A1E', m, .2)
        for i in range(5):
            k = mul(m, at(0, 0, i * 72, art.dice.uniform(.96, 1.04)))
            art.fill(P('M 0 1 C -6 -4 -13 -12 -9 -19 C -7 -22.500 -3.500 -20.500 -1.500 -22 C 1 -23.500 3 -20.500 6 -21 C 13 -18 8 -5 0 1 Z'), G((0, 0), (0, -22), *tones), k)
            art.line(P('M 0 -2 Q -1 -11 -3 -16 M 0 -2 Q 1.500 -10 4 -15'), tones[0], .7, k, .5)
        art.line(P('M 0 0 Q 5 -6 11 -13'), '#FFE59A', 2, m)
        for a, b in ((9.5, -14.5), (12.5, -14.5), (12.8, -11.5), (8.5, -11.8), (10.8, -12.6)):
            art.fill(ellipse(a, b, 1.35), '#FFC22E', m)

    hibiscus(303, 100, 1.02, 10, ('#A80F3E', '#F0406E', '#FF9DB0'))
    hibiscus(276, 101, .66, 50, ('#C4540C', '#FF9A3D', '#FFD59A'))
    monstera(art, *polar(131, 93), .72, 126, fresh)
    monstera(art, *polar(148, 93), .58, 162, deep)
    hibiscus(138, 100, .56, 30, ('#A80F3E', '#F0406E', '#FF9DB0'))
    return art


def crystals():
    art = Art(20)
    ring(art, 2.2, '#E8D5FF', '#9A6BEA', '#3C1C8A')

    def crystal(turn, far, long, wide, lean, tones):
        m = at(*polar(turn, far), lean)
        a, b = wide / 2, long
        point = lambda *xy: Path_(('M', [xy[0]]), ('L', list(xy[1:])), ('Z', []))
        art.fill(point((-a, 4), (-a, -b * .74), (-a * .1, -b), (a, -b * .68), (a, 4), (0, 9)), G((-a, 0), (a, -b), *tones), m)
        art.fill(point((-a, 4), (-a, -b * .74), (-a * .1, -b), (-a * .25, -b * .62), (-a * .25, 7)), '#FFFFFF', m, .34)
        art.fill(point((a * .45, 6), (a * .45, -b * .6), (-a * .1, -b), (a, -b * .68), (a, 4)), '#1E0B5C', m, .3)
        art.line(Path_(('M', [(-a * .25, 5)]), ('L', [(-a * .25, -b * .62), (-a * .1, -b)])), '#FFFFFF', .8, m, .75)

    violet, blue, rosy = ('#4A21A8', '#8E5BF0', '#DCC2FF'), ('#1F3FA8', '#4F8DF2', '#BFE3FF'), ('#8A1F8E', '#D95BD6', '#FFC4F2')
    for args in ((206, 90, 22, 9, 232, blue), (152, 90, 21, 9, 128, rosy), (214, 89, 15, 7, 254, violet), (143, 89, 15, 7, 108, blue), (197, 88, 30, 11, 212, violet), (161, 88, 29, 11, 147, violet),
                 (188, 87, 24, 10, 194, rosy), (171, 87, 25, 10, 164, blue), (180, 86, 33, 13, 179, violet)):
        crystal(*args)
    for args in ((48, 90, 17, 8, 56, violet), (39, 90, 12, 6.5, 30, rosy), (57, 90, 11, 6, 82, blue)):
        crystal(*args)
    for turn, far, size in ((222, 108, 5), (133, 107, 4), (64, 106, 3.6), (306, 101, 4.4), (316, 107, 2.6)):
        twinkle(art, *polar(turn, far), size, '#F5E9FF')
    return art


# the small things on the corner of a picture, in a field 100 by 100

def small(make):
    make.small = True
    return make


@small
def crown():
    art = Art()
    m = at(50, 58, 0, 1.12)
    art.fill(P('M -33 12 C -33 5 33 5 33 12 C 33 20 -33 20 -33 12 Z'), '#6E3F08', m)
    art.fill(P('M -33 14 L -39 -17 L -20 -2 L 0 -29 L 20 -2 L 39 -17 L 33 14 C 20 21 -20 21 -33 14 Z'), G((-30, -22), (28, 18), '#FFF0AE', '#F0B53A', '#B06E14'), m)
    art.fill(P('M 0 -29 L 20 -2 L 39 -17 L 33 14 C 24 18.500 12 19.300 0 19.300 Z'), '#8A5510', m, .2)
    for a, b in ((-39, -18), (0, -30), (39, -18)):
        art.fill(ellipse(a, b, 4.8), G((a - 4, b - 4), (a + 4, b + 4), '#FFF9DC', '#D9982A'), m)
    art.line(P('M -33.500 8.500 C -20 16 20 16 33.500 8.500'), '#FFF6CF', 2, m, .95)
    for a, tones in ((0, ('#FFA6B1', '#D11F45', '#6D0A26')), (-18, ('#A9F0D0', '#1FA872', '#0A4F3A')), (18, ('#A9F0D0', '#1FA872', '#0A4F3A'))):
        gem(art, 50 + a * 1.12, 58 + (4 if a == 0 else 1.4), .95 if a == 0 else .72, 0, *tones)
    return art


@small
def santa():
    art = Art()
    art.fill(P('M 14 70 C 14 38 36 14 62 18 C 78 20 90 34 90 50 C 82 44 76 44 74 50 C 72 58 76 64 78 72 Z'), G((24, 20), (76, 74), '#FF6B62', '#D8232F', '#8E0F1E'))
    art.fill(P('M 74 50 C 66 40 56 34 46 34 C 60 40 68 54 68 71 L 78 72 C 76 64 72 58 74 50 Z'), '#5E0813', light=.38)
    art.line(P('M 24 56 C 28 40 40 28 54 26'), '#FFB3AC', 2.4, light=.7)
    for x, y, r in ((14, 74, 9), (26, 77, 9.5), (39, 78, 10), (52, 78, 10), (65, 77, 9.5), (77, 74, 9)):
        art.fill(ellipse(x + 1, y + 2, r), '#A9BEDB')
    for x, y, r in ((14, 73, 9), (26, 75.5, 9.5), (39, 76.5, 10), (52, 76.5, 10), (65, 75.5, 9.5), (77, 73, 9)):
        art.fill(ellipse(x, y, r), G((x, y - r), (x, y + r), '#FFFFFF', '#E3ECF8'))
    art.fill(ellipse(91, 57, 9), '#A9BEDB')
    art.fill(ellipse(90, 55, 9), G((86, 47), (94, 64), '#FFFFFF', '#DCE7F6'))
    return art


@small
def horns():
    art = Art()
    for side in (-1, 1):
        m = mul((side, 0, 0, 1, 50, 0), at(0, 0))
        art.fill(P('M 12 78 C 10 60 22 50 30 40 C 36 32 38 22 34 10 C 50 24 52 48 42 62 C 36 71 30 76 26 82 C 21 84 15 82 12 78 Z'), G((14, 60), (46, 40), '#FF7A6B', '#D3213C', '#6E0A24'), m)
        art.line(P('M 17 74 C 18 62 27 54 34 45 C 39 38 41 30 40 24'), '#FFC1B5', 2.2, m, .7)
        for a in ('M 15 68 C 21 72 28 73 33 71', 'M 20 58 C 26 62 33 63 40 61', 'M 28 48 C 33 51 39 52 45 50'):
            art.line(P(a), '#5A0719', 2, m, .4)
    return art


@small
def ears():
    art = Art()
    for side in (-1, 1):
        m = (side, 0, 0, 1, 50, 0)
        art.fill(P('M 2 82 C 6 62 16 34 38 12 C 42 8 45 10 45.500 15 C 48 38 48 62 44 84 Z'), G((12, 60), (46, 40), '#6B6480', '#3D384C', '#211E2C'), m)
        art.fill(P('M 13 82 C 16 64 24 44 38 27 C 40.500 44 40 64 37 82 Z'), G((20, 30), (28, 84), '#FFC0CD', '#EE7E99'), m)
        for a in ('M 16 81 Q 17 68 24 58', 'M 22 82 Q 22 72 28 64'):
            art.line(P(a), '#FFF1F3', 2.4, m, .85)
        art.line(P('M 8 76 C 14 54 24 32 40 15'), '#A79FC0', 1.6, m, .7)
    return art


@small
def halo():
    art = Art()
    art.line(ellipse(50, 50, 38, 15), '#FFE27A', 14, light=.2)
    art.line(ellipse(50, 51.5, 38, 15), '#A86A10', 8)
    art.line(ellipse(50, 50, 38, 15), G((14, 40), (86, 62), '#FFF7D1', '#F6C445', '#FFE99A'), 8)
    art.line(P('M 16 44 C 24 34 60 31 76 40'), '#FFFFFF', 2, light=.9)
    twinkle(art, 84, 28, 9, '#FFF6CF')
    twinkle(art, 16, 72, 6, '#FFF6CF')
    return art


@small
def flower():
    art = Art(3)
    leaf(art, 34, 66, 1.35, 232, '#1F5B33', '#3F9A50', '#9BD97A')
    leaf(art, 66, 68, 1.25, 130, '#1F5B33', '#3F9A50', '#9BD97A')
    blossom(art, 50, 48, 2.0, 0)
    return art


@small
def star_():
    art = Art()
    points = [(50 + math.cos(math.radians(i * 36 - 90)) * (42 if i % 2 == 0 else 20), 54 + math.sin(math.radians(i * 36 - 90)) * (42 if i % 2 == 0 else 20)) for i in range(10)]
    whole = Path_(('M', [points[0]]), ('L', points[1:]), ('Z', []))
    art.fill(whole, '#B56E0C')
    art.line(whole, '#B56E0C', 7)
    art.fill(whole, G((24, 16), (74, 92), '#FFF0A0', '#FFC02E', '#EE8E12'), at(0, -1.500))
    # every ray has a light and a dark side
    for i in range(0, 10, 2):
        art.fill(Path_(('M', [(50, 54)]), ('L', [points[i], points[(i + 1) % 10]]), ('Z', [])), '#B5600A', at(0, -1.500), .26)
        art.fill(Path_(('M', [(50, 54)]), ('L', [points[i], points[(i - 1) % 10]]), ('Z', [])), '#FFFFFF', at(0, -1.500), .2)
    return art


@small
def bow():
    art = Art()
    for side in (-1, 1):
        m = (side, 0, 0, 1, 50, 0)
        art.fill(P('M 3 54 C 10 66 14 78 28 90 L 31 78 L 41 78 C 28 70 18 58 9 50 Z'), G((6, 52), (34, 90), '#F0407A', '#A8184C'), m)
        art.fill(P('M 2 47 C 12 22 34 12 43 22 C 50 32 50 62 42 70 C 32 76 12 66 2 53 Z'), G((14, 16), (40, 76), '#FFA9C6', '#F2578C', '#B71F58'), m)
        art.fill(P('M 6 49 C 16 38 28 32 38 32 C 30 42 30 54 38 62 C 26 62 14 58 6 51 Z'), '#7E0E3A', m, .38)
        art.line(P('M 12 36 C 20 24 32 18 40 25'), '#FFFFFF', 2, m, .7)
    art.fill(P('M 38 44 C 38 36 62 36 62 44 L 62 56 C 62 64 38 64 38 56 Z'), G((40, 38), (60, 62), '#FFB9D0', '#EE4A82', '#A8184C'))
    art.line(P('M 44 42 L 44 57 M 51 41 L 51 58'), '#8E1244', 1.5, light=.45)
    return art


@small
def heart():
    art = Art()
    body = P('M 50 90 C 18 68 6 50 8 33 C 10 14 36 8 50 28 C 64 8 90 14 92 33 C 94 50 82 68 50 90 Z')
    art.fill(body, '#8E0A2C', at(0, 2.500))
    art.fill(body, G((26, 12), (70, 88), '#FF8E9C', '#F52F55', '#B80D38'))
    art.fill(P('M 88 26 C 92 46 78 64 50 84 C 72 74 96 54 92 33 C 91.500 30 90 28 88 26 Z'), '#7E0628', light=.35)
    art.fill(P('M 17 36 C 17 25 27 19 35 23 C 27 25 22 32 22 42 C 19 42 17 40 17 36 Z'), '#FFFFFF', light=.85)
    return art


@small
def bolt():
    art = Art()
    body = P('M 58 6 L 18 56 L 44 56 L 34 94 L 82 38 L 54 38 Z')
    art.line(body, '#C46A08', 9)
    art.line(body, '#FFD43B', 5)
    art.fill(body, G((36, 8), (62, 92), '#FFF6A8', '#FFD43B', '#FF9F1C'))
    art.fill(P('M 58 6 L 18 56 L 28 56 L 56 17 Z'), '#FFFFFF', light=.6)
    art.fill(P('M 34 94 L 82 38 L 72 38 L 40 74 Z'), '#E07A0A', light=.5)
    return art


@small
def leaf_():
    art = Art()
    leaf(art, 62, 90, 2.15, -38, '#1F5B33', '#4DAE58', '#B4EA8C')
    leaf(art, 44, 92, 2.9, 22, '#17502C', '#3F9A50', '#A8E083')
    return art


@small
def letter():
    art = Art()
    art.fill(ellipse(50, 52, 42), '#12307E')
    art.fill(ellipse(50, 50, 42), G((22, 14), (76, 88), '#8FB4FF', '#3D6CF5', '#1E3FB8'))
    art.line(ellipse(50, 50, 37.5), '#FFFFFF', 1.6, light=.35)
    art.fill(P('M 30 72 L 30 28 L 43 28 L 58 52 L 58 28 L 70 28 L 70 72 L 57.500 72 L 42 47 L 42 72 Z'), '#0F2A73', at(1, 2.6), .35)
    art.fill(P('M 30 72 L 30 28 L 43 28 L 58 52 L 58 28 L 70 28 L 70 72 L 57.500 72 L 42 47 L 42 72 Z'), G((40, 28), (60, 72), '#FFFFFF', '#DCE6FF'))
    return art


SMALL = {'crown': crown, 'santa': santa, 'horns': horns, 'ears': ears, 'halo': halo, 'flower': flower, 'star': star_, 'bow': bow, 'heart': heart, 'bolt': bolt, 'leaf': leaf_, 'letter': letter}


def butterfly(art, x, y, size, turn, dark, middle, light, side=1.0):
    for hand in (-1, 1):
        m = mul(at(x, y, turn, size), (hand * (side if hand > 0 else 1), 0, 0, 1, 0, 0))
        upper = P('M 0.800 0 C 2 -14 16 -22 20.500 -14 C 23 -7 13 1.500 0.800 0 Z')
        lower = P('M 0.800 0.500 C 9 0 17 5 14 12 C 11 17.500 3 10 0.800 0.500 Z')
        art.fill(lower, G((1, 0), (15, 14), middle, light), m)
        art.fill(P('M 1.500 1.500 C 7 2.500 11.500 6 10.500 10 C 8.500 12.500 4 8 1.500 1.500 Z'), dark, m, .3)
        art.fill(upper, G((1, 0), (20, -17), dark, middle, light), m)
        art.fill(P('M 2 -1 C 5 -9 12 -14.500 16.500 -12.500 C 17 -8 9 -2.500 2 -1 Z'), light, m, .4)
        art.line(upper, dark, 1, m, .85)
        art.line(lower, dark, .9, m, .7)
        for a, b in ((18.6, -13.4), (17.6, -9.4), (12.6, 11.6)):
            art.fill(ellipse(a, b, .95), '#FFFFFF', m, .9)
        art.line(P('M 0.400 -5 Q 2 -11 5.500 -13'), dark, .7, m)
    art.line(P('M 0 -5 L 0 8'), dark, 2, at(x, y, turn, size))


def butterflies():
    art = Art(21)
    ring(art, 2, '#D9F1FF', '#5FA8E8', '#6A4BD0')
    art.line(smooth([polar(t, f) for t, f in ((216, 97), (238, 105), (262, 96), (284, 104), (302, 98))]), '#CFE6FF', 1, light=.5)
    butterfly(art, *polar(312, 101), 1.42, -34, '#27348F', '#4C7CF0', '#9BD8FF')
    butterfly(art, *polar(222, 100), .92, 28, '#6A1E86', '#C457DD', '#FFC2F3', .72)
    butterfly(art, *polar(64, 102), .84, 36, '#0F5C74', '#26B2C4', '#B4F5EA', .8)
    butterfly(art, *polar(131, 102), .6, -20, '#27348F', '#6C93F6', '#C9E6FF', .7)
    for turn, far, size in ((262, 101, 4), (285, 108, 2.6), (90, 103, 3), (346, 104, 3.4), (150, 101, 2.6)):
        twinkle(art, *polar(turn, far), size, '#FFFFFF', .95)
    return art


def garland():
    art = Art(22)
    ring(art, 1.8, '#D7F0DC', '#4C9A66', '#153F2A')
    wire = [polar(t, 95 + 5.5 * math.cos(math.radians(t * 10))) for t in range(0, 360, 6)]
    art.line(smooth(wire, True), '#0E2E20', 2.6)
    art.line(smooth(wire, True), '#3D8A5B', 1.2)
    tones = (('#8E0F1E', '#F0394A', '#FFB0B4'), ('#9A5B06', '#FFC02E', '#FFF0A8'), ('#0C5A8C', '#38AEEF', '#C2ECFF'), ('#12703F', '#3FCF7F', '#C4FBD6'), ('#7A1F8E', '#D25BE6', '#FBC9FF'))
    for i in range(18):
        turn = i * 20 + 10
        x, y = polar(turn, 97)
        m = at(x, y, turn + art.dice.uniform(-16, 16) + 180, 1.0)
        dark, middle, light = tones[i % 5]
        art.fill(ellipse(0, -8, 11, 12), middle, m, .14)
        art.fill(P('M -2.600 -1 L -2.600 2.500 L 2.600 2.500 L 2.600 -1 Z'), '#1F4B36', m)
        art.fill(P('M -2.800 -0.500 C -7 -6 -5 -12.500 0 -17 C 5 -12.500 7 -6 2.800 -0.500 Z'), G((-4, 0), (3, -15), dark, middle, light), m)
        art.fill(P('M -3 -5 C -3.800 -8 -2.600 -11 -0.800 -13 C -1.400 -10 -1.600 -7 -1.500 -5 Z'), '#FFFFFF', m, .7)
    return art


def lavender():
    art = Art(23)
    ring(art, 2, '#EDE3FF', '#A88AE0', '#4F3A8A')

    def sprig(x, y, turn, size):
        m = at(x, y, turn, size)
        art.line(P('M 0 12 Q 2 -10 0 -34'), '#5E8F5A', 1.4, m)
        for i in range(9):
            far = -8 - i * 3.6
            wide = 1.12 - i * .075
            for side in (-1, 1):
                k = mul(m, at(side * 1.2, far, side * (44 - i * 2.4), wide))
                art.fill(P('M 0 1 C -3.400 -1 -3.200 -7 0 -9.400 C 3.200 -7 3.400 -1 0 1 Z'), G((0, 1), (0, -9), '#5B3FA8', '#9B78E6', '#D9C6FF'), k)
        art.fill(P('M 0 1 C -3 -1 -3 -6 0 -9 C 3 -6 3 -1 0 1 Z'), G((0, 1), (0, -9), '#7A5BD0', '#E6D9FF'), mul(m, at(0, -38, 0, .8)))

    for turn, lean, size in ((236, -58, .8), (222, -44, .95), (124, 58, .8), (138, 44, .95), (209, -30, 1.02), (151, 30, 1.02)):
        sprig(*polar(turn, 96), lean, size)
    for turn, lean, size in ((216, 236, .7), (144, 124, .7), (200, 212, .6), (160, 148, .6)):
        leaf(art, *polar(turn, 97), size, lean, '#3A6B46', '#7FB07A', '#C4E3B4', wide=size * .6)
    x, y = polar(180, 98)
    for side in (-1, 1):
        k = (side, 0, 0, 1, x, y)
        art.fill(P('M 0 0 C 7 -9 21 -10 22 -1 C 22 8 8 8 0 0 Z'), G((0, -8), (20, 7), '#FFFFFF', '#C9B4F2', '#8E70D0'), k)
        art.fill(P('M 5 -1 C 9 -5 16 -5 17 -1 C 16 3 9 3 5 -1 Z'), '#4F3A8A', k, .3)
        art.fill(P('M 0 0 C 3 7 8 13 14 18 L 7 18.500 L 4 23 C 0 15 -1 7 0 0 Z'), G((0, 0), (9, 21), '#C9B4F2', '#8E70D0'), k)
    art.fill(ellipse(x, y, 5.4, 4.8), G((x - 4, y - 5), (x + 4, y + 5), '#FFFFFF', '#A88AE0'))
    return art


def honey():
    art = Art(24)
    ring(art, 2.4, '#FFF0B0', '#F2A922', '#8E4F08')

    def cell(a, b, tones, light=1.0, full=True):
        x0, y0 = polar(134, 114)
        x, y = x0 + (a + b / 2) * 19, y0 + b * 16.4
        points = [(x + math.cos(math.radians(60 * i + 30)) * 9.8, y + math.sin(math.radians(60 * i + 30)) * 9.8) for i in range(6)]
        body = Path_(('M', [points[0]]), ('L', points[1:]), ('Z', []))
        if full:
            art.fill(body, G((x - 7, y - 9), (x + 7, y + 9), *tones), light=light)
        art.line(body, '#B8690C', 2.1)
        art.line(body, '#FFE08A', .8, light=.8)
        if full:
            art.fill(ellipse(x - 3.2, y - 3.8, 2.2, 1.5), '#FFFFFF', light=.75)

    amber, deep = ('#FFE48A', '#F7B02A', '#C9730A'), ('#FFC94A', '#E08A12', '#8E4A06')
    for a, b, tones, full in ((0, -3, amber, False), (1, -3, amber, True), (0, -2, deep, True), (1, -2, amber, True), (-1, 0, amber, True), (0, -1, amber, True), (1, -1, deep, False), (0, 0, deep, True), (-2, 1, deep, True), (-1, 1, amber, True), (-3, 1, amber, False)):
        cell(a, b, tones, full=full)
    x, y = polar(152, 101)
    art.fill(P('M -4 0 C -4 8 -3 12 -3 16 C -3 20 3 20 3 16 C 3 12 4 8 4 0 Z'), G((-3, 0), (3, 18), '#FFD764', '#E08A12'), at(x + 6, y + 12))

    def bee(turn, far, size, lean):
        m = at(*polar(turn, far), lean, size)
        for a, w in ((-26, .8), (8, 1)):
            art.fill(P('M 0 0 C -9 -7 -9 -20 0 -23 C 9 -20 9 -7 0 0 Z'), G((0, 0), (0, -23), '#BFE3F7', '#FFFFFF'), mul(m, at(-1, -5, a, w)), .88)
            art.line(P('M 0 0 C -9 -7 -9 -20 0 -23 C 9 -20 9 -7 0 0 Z'), '#7FAECB', .8, mul(m, at(-1, -5, a, w)), .8)
        art.fill(ellipse(0, 0, 13, 9), G((-3, -8), (4, 9), '#FFE27A', '#FFBE2A', '#D9820F'), m)
        art.fill(P('M -5 -8.300 C -8 -3 -8 3 -5 8.300 L -1 8.900 C -4 3 -4 -3 -1 -8.900 Z'), '#3A2410', m)
        art.fill(P('M 3.500 -8.600 C 0.500 -3 0.500 3 3.500 8.600 L 7.300 7.500 C 4.500 3 4.500 -3 7.300 -7.500 Z'), '#3A2410', m)
        art.fill(ellipse(13, -1, 6), G((9, -6), (17, 5), '#5A3A1C', '#2A1808'), m)
        art.fill(ellipse(15, -2.2, 1.3), '#FFFFFF', m)
        art.line(P('M 15 -6 Q 17 -11 21 -11.500 M 12 -6.500 Q 12.500 -12 16 -13.500'), '#2A1808', 1, m)

    bee(316, 102, .98, 14)
    bee(48, 104, .6, -16)
    return art


def pixel():
    art = Art(25)
    ring(art, 3.4, '#8DF0B4', '#38C172', '#157A48')

    def picture(turn, far, size, rows, tones, lean=0):
        x, y = polar(turn, far)
        w, h = len(rows[0]), len(rows)
        m = at(x, y, lean, size)
        for j, row in enumerate(rows):
            for i, sign in enumerate(row):
                if sign != '.':
                    a, b = i - w / 2, j - h / 2
                    art.fill(Path_(('M', [(a, b)]), ('L', [(a + 1.03, b), (a + 1.03, b + 1.03), (a, b + 1.03)]), ('Z', [])), tones[sign], m)

    full = {'o': '#4A0818', 'r': '#F0394A', 'l': '#FF9BA2', 'w': '#FFFFFF', 'd': '#B4182C'}
    heart_ = ('.ooo.ooo.', 'orrroorrdo'[:9], 'orwrrrrdo', 'orrrrrrdo', '.orrrrdo.', '..orrdo..', '...odo...', '....o....')
    for i, turn in enumerate((300, 317, 334)):
        picture(turn, 102, 2.0, heart_, full)
    coin = ('..oooo..', '.oyyyyo.', 'oyhyydyo', 'oyhyydyo', 'oyhyydyo', 'oyhyydyo', '.oyyyyo.', '..oooo..')
    gold = {'o': '#7A4406', 'y': '#FFC62E', 'h': '#FFF3B0', 'd': '#D98A12'}
    picture(58, 102, 2.05, coin, gold)
    picture(76, 105, 1.4, coin, gold)
    pad = ('...oooooooooooo...', '..olllllllllllLo..', '.ollkllllllllbLLo.', '.olkkkllssllaLcLo.', '.ollkllllllllgLLo.', '.olllllooooolllLo.', '.ollLoo.....oolLo.', '..ooo.........oo..')
    picture(180, 103, 2.35, pad, {'o': '#1C2338', 'l': '#E9EEFA', 'L': '#B4BEDC', 'k': '#2E3653', 's': '#8A95BA', 'a': '#38AEEF', 'b': '#FFC62E', 'c': '#F0394A', 'g': '#38C172'})
    for turn, far, tone in ((222, 100, '#8DF0B4'), (229, 106, '#38C172'), (238, 100, '#BFFAD6'), (138, 100, '#8DF0B4'), (130, 106, '#38C172'), (121, 100, '#BFFAD6')):
        x, y = polar(turn, far)
        art.fill(Path_(('M', [(x - 2.6, y - 2.6)]), ('L', [(x + 2.6, y - 2.6), (x + 2.6, y + 2.6), (x - 2.6, y + 2.6)]), ('Z', [])), tone)
    return art


def candy():
    art = Art(26)
    ring(art, 2.6, '#FFE3F0', '#FF9CC4', '#D9508E')

    def lolly(turn, far, size, lean, tones):
        m = at(*polar(turn, far), lean, size)
        art.line(P('M 0 12 L 0 42'), '#D9C9E6', 3.6, m)
        art.line(P('M -0.700 12 L -0.700 42'), '#FFFFFF', 1.5, m)
        art.fill(ellipse(0, 1.8, 15.5), '#5E1240', m, .2)
        art.fill(ellipse(0, 0, 15.5), tones[0], m)
        for i in range(6):
            k = mul(m, at(0, 0, i * 60))
            art.fill(P('M 0 0 C 6 -1.500 9.500 -6 8.800 -12.700 C 6.500 -14.600 3.400 -15.500 0.600 -15.500 C 4.500 -10 4 -4 0 0 Z'), tones[1], k)
        art.fill(P('M -11 -4 C -9 -10 -4 -12.500 0 -12.500 C -4 -10.500 -8 -7.500 -9 -3 Z'), '#FFFFFF', m, .6)

    def sweet(turn, far, size, lean, tones):
        m = at(*polar(turn, far), lean, size)
        for side in (-1, 1):
            k = mul(m, (side, 0, 0, 1, 0, 0))
            art.fill(P('M 8 0 L 21 -8 L 18.500 -2.500 L 22 1 L 18 3 L 20 9 Z'), G((8, 0), (21, 0), tones[2], tones[1]), k)
            art.line(P('M 10 0 L 17 -3.500 M 10 0.500 L 17 4'), '#FFFFFF', .8, k, .6)
        art.fill(ellipse(0, 0, 10.5, 9), G((-4, -8), (4, 9), *tones), m)
        art.line(P('M -5 -7.500 C -8.500 -2 -8 3 -4 8 M 2 -8.600 C -1.500 -3 -1.500 3 2 8.600'), '#FFFFFF', 1.7, m, .65)
        art.fill(ellipse(-3.500, -4.500, 2.4, 1.5), '#FFFFFF', m, .8)

    lolly(218, 102, 1.02, -160, ('#FFFFFF', '#FF5E9C'))
    lolly(147, 101, .82, 140, ('#FFF6C9', '#FF9A3D'))
    sweet(180, 101, 1, 12, ('#D8FBF1', '#3FCFB0', '#0F8A74'))
    sweet(196, 107, .62, -34, ('#FFE3F0', '#F0609E', '#A81E5E'))
    sweet(165, 107, .62, 40, ('#E6DBFF', '#9B78F0', '#5B38B0'))
    sweet(48, 101, .8, -36, ('#FFF3B0', '#FFB52E', '#C46A08'))
    for turn, far, lean, tone in ((68, 99, 20, '#3FCFB0'), (76, 105, 80, '#FF5E9C'), (86, 99, 140, '#9B78F0'), (300, 99, 40, '#FFB52E'), (310, 105, 100, '#3FCFB0'), (321, 99, 10, '#FF5E9C'), (289, 104, 150, '#9B78F0')):
        art.line(P('M -2.600 0 L 2.600 0'), tone, 3, at(*polar(turn, far), lean))
        art.line(P('M -2 -0.700 L 1 -0.700'), '#FFFFFF', .8, at(*polar(turn, far), lean), .7)
    return art


# what flies, in a field 48 by 48

def one(paint):
    """A thing of one drawing around the middle of its field."""
    def make():
        art = Art(1)
        paint(art)
        return art
    return make


def lantern(art):
    art.fill(ellipse(24, 27, 17, 19), '#FF9A2E', light=.16)
    art.line(P('M 24 3 L 24 10'), '#5E2A10', 1)
    art.fill(P('M 16 10 L 32 10 L 34 14 L 14 14 Z'), G((14, 10), (34, 14), '#C4762A', '#7A3A10'))
    art.fill(P('M 14 14 C 5 20 7 34 16 39 L 32 39 C 41 34 43 20 34 14 Z'), G((10, 14), (36, 40), '#FFD98A', '#FF9A3D', '#D9481E'))
    art.fill(P('M 19 14 C 14 21 14 32 20 39 L 28 39 C 34 32 34 21 29 14 Z'), '#FFF3C4', light=.5)
    art.line(P('M 14 14 C 5 20 7 34 16 39 M 19 14 C 14 21 14 32 20 39 M 29 14 C 34 21 34 32 28 39'), '#A8380F', .7, light=.6)
    art.fill(P('M 17 39 L 31 39 L 29.500 42 L 18.500 42 Z'), '#7A3A10')


def bubble(art):
    art.fill(ellipse(24, 24, 21), G((10, 8), (38, 42), '#FFFFFF', '#CFEFFF', '#FFFFFF'), light=.13)
    art.line(ellipse(24, 24, 21), G((8, 8), (40, 40), '#FFFFFF', '#BFE8FF', '#FFD9F3', '#FFFFFF'), 1.5, light=.85)
    art.line(P('M 9.500 19 C 11.500 13.500 15 10.500 19.500 9'), '#FFFFFF', 2.6, light=.9)
    art.fill(ellipse(34.5, 35.5, 2.2, 1.7), '#FFFFFF', light=.8)


def feather(art):
    m = at(24, 44, 14)
    art.fill(P('M 0 0 C -9 -9 -10 -27 -1 -42 C 9 -31 10 -11 0 0 Z'), G((-6, 0), (5, -40), '#B9C9EA', '#EDF3FF', '#FFFFFF'), m)
    for a, b in ((-7, -12), (6.8, -16), (-7.2, -24)):
        art.line(Path_(('M', [(a, b)]), ('L', [(a * .2, b + 5)])), '#9FB2D9', .9, m, .7)
    art.line(P('M 0 4 Q 1 -18 -1 -38'), '#8FA2CC', 1, m)


def cloud_(art):
    m = at(25, 28, 0, .84)
    body = P('M -20 12 C -31 12 -31 -3 -20 -4 C -21 -15 -7 -18 -2 -10 C 3 -21 19 -17 18 -5 C 29 -6 30 12 19 12 Z')
    art.fill(body, G((0, -17), (0, 12), '#FFFFFF', '#F1F5FF', '#C4D5F4'), m)
    art.line(P('M -1 -9 C 4 -18 15 -15 16.500 -6'), '#FFFFFF', 1.4, m)
    art.line(P('M -16 8 C -9 10.500 8 10.500 15 8'), '#A9C0EA', 1.2, m, .5)


def quaver(art):
    m = at(22, 26, 8, 1.35)
    tones = ('#FFFFFF', '#D9E3FF')
    art.fill(ellipse(-4, 9, 5, 3.8), G((-8, 5), (0, 13), *tones), m)
    art.fill(P('M -1 9 L -1 -14 L 1.500 -14 C 2.500 -8 10 -7 8.500 1 C 6.500 -2.500 4 -3.500 1.500 -4 L 1.500 9 Z'), G((0, -14), (0, 9), *tones), m)


SPRITES = {
    'petal': one(lambda a: (a.fill(PETAL, G((0, 1), (0, -19), '#F07FA8', '#FFBFD3', '#FFF1F5'), at(24, 44, 0, 2.05)), a.line(P('M 0 -3 Q 1 -9 0 -13.500'), '#E56C98', .7, at(24, 44, 0, 2.05), .5))),
    'maple': one(lambda a: maple(a, 24, 24, 1.4, 0, '#A83A12', '#EE7A28', '#FFC76A')),
    'maple2': one(lambda a: maple(a, 24, 24, 1.4, 0, '#8A1C16', '#D8452C', '#FF9A72')),
    'leaf': one(lambda a: leaf(a, 24, 45, 1.58, 0, '#B97A0E', '#F2B434', '#FFE79A')),
    'flake': one(lambda a: snowflake(a, 24, 24, 2.1)),
    'heart': one(lambda a: [a.shapes.append((p(at(0, 0, 0, .48)), q(at(0, 0, 0, .48)) if isinstance(q, G) else q, w and w * .48, l, b)) for p, q, w, l, b in heart().shapes]),
    'lantern': one(lantern), 'bubble': one(bubble), 'feather': one(feather), 'note': one(quaver), 'cloud': one(cloud_), 
    'star': one(lambda a: twinkle(a, 24, 24, 22)),
    'fly': one(lambda a: butterfly(a, 24, 26, 1.02, 0, '#27348F', '#4C7CF0', '#9BD8FF')),
    'fly2': one(lambda a: butterfly(a, 24, 26, 1.02, 0, '#8E2A0F', '#F28A2E', '#FFDC9A')),
    'blossom': one(lambda a: blossom(a, 24, 24, 1.18)),
}

FRAMES = [sakura, laurel, royal, wings, space, night, sea, flame, winter, autumn, meadow, roses, tropic, lavender, butterflies, honey, crystals, rainbow, cat, music, tech, pixel, garland, candy]


# writing

def hexa(color, light):
    return '#%02X%s' % (round(255 * light), color[1:])


def svg(art, defs, back):
    out = []
    for path, paint, width, light, behind in art.shapes:
        if behind != back:
            continue
        if isinstance(paint, G):
            name = f'g{id(defs)}_{len(defs)}'
            stops = ''.join(f'<stop offset="{i / (len(paint.colors) - 1)}" stop-color="{c}"/>' for i, c in enumerate(paint.colors))
            defs.append(f'<linearGradient id="{name}" gradientUnits="userSpaceOnUse" x1="{paint.a[0]:.2f}" y1="{paint.a[1]:.2f}" x2="{paint.b[0]:.2f}" y2="{paint.b[1]:.2f}">{stops}</linearGradient>')
            tone = f'url(#{name})'
        else:
            tone = paint
        style = f'fill="{tone}"' if width is None else f'fill="none" stroke="{tone}" stroke-width="{width:.2f}" stroke-linecap="round" stroke-linejoin="round"'
        out.append(f'<path d="{path.text()}" {style} opacity="{light}"/>')
    return ''.join(out)


def vector(art, back, side=240):
    out = []
    for path, paint, width, light, behind in art.shapes:
        if behind != back:
            continue
        kind = 'fill' if width is None else 'stroke'
        more = '' if width is None else f' android:strokeWidth="{width:.2f}" android:strokeLineCap="round" android:strokeLineJoin="round"'
        if isinstance(paint, G):
            items = ''.join(f'<item android:offset="{i / (len(paint.colors) - 1):.2f}" android:color="{hexa(c, light)}"/>' for i, c in enumerate(paint.colors))
            out.append(f'    <path android:pathData="{path.text()}"{more}><aapt:attr name="android:{kind}Color"><gradient android:type="linear" android:startX="{paint.a[0]:.2f}" '
                       f'android:startY="{paint.a[1]:.2f}" android:endX="{paint.b[0]:.2f}" android:endY="{paint.b[1]:.2f}">{items}</gradient></aapt:attr></path>')
        else:
            out.append(f'    <path android:pathData="{path.text()}"{more} android:{kind}Color="{hexa(paint, light)}"/>')
    if not out:
        return None
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by Tools/ngram/art.py -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
            f'    android:width="{side}dp" android:height="{side}dp" android:viewportWidth="{side}" android:viewportHeight="{side}">\n' + '\n'.join(out) + '\n</vector>\n')


def preview(file):
    cells, kept = [], []
    for i, make in enumerate(FRAMES):
        art, defs = make(), []
        kept.append(defs)
        behind, front = svg(art, defs, True), svg(art, defs, False)
        tone = ('#8F7AE5', '#F2A65E', '#5BB8D9', '#E98BA9')[i % 4]
        cells.append(f'<svg viewBox="0 0 240 240"><defs>{"".join(defs)}<linearGradient id="f{i}" x1="0" y1="0" x2="0" y2="1"><stop stop-color="{tone}"/><stop offset="1" stop-color="{tone}" stop-opacity=".72"/></linearGradient></defs>'
                     f'{behind}<circle cx="120" cy="120" r="88" fill="#fff"/><circle cx="120" cy="120" r="88" fill="url(#f{i})"/><text x="120" y="141" font-family="Roboto,Segoe UI" font-weight="700" font-size="58" fill="#fff" text-anchor="middle">АВ</text>{front}</svg>')
    things = []
    for make in SMALL.values():
        art, defs = make(), []
        kept.append(defs)
        front = svg(art, defs, False)
        things.append(f'<svg viewBox="0 0 100 100" style="width:112px;height:112px"><defs>{"".join(defs)}</defs>{front}</svg>')
    for make in SPRITES.values():
        art, defs = make(), []
        kept.append(defs)
        front = svg(art, defs, False)
        things.append(f'<svg viewBox="0 0 48 48" style="width:80px;height:80px"><defs>{"".join(defs)}</defs>{front}</svg>')
    page = ('<!doctype html><meta charset="utf-8"><style>body{margin:0;display:grid;grid-template-columns:repeat(5,280px);background:#3A4270}svg{width:280px;height:280px}.l{background:#fff}.s svg{width:74px;height:74px}.s{grid-column:1/-1;background:#fff;display:flex}</style>'
            + ''.join(cells) + '<div class="s">' + ''.join(cells) + '</div><div style="grid-column:1/-1;display:flex;flex-wrap:wrap">' + ''.join(things) + '</div>')
    Path(file).write_text(page, encoding='utf-8')


def write():
    for name, make in SMALL.items():
        file = PLACE / f'ngram_decor_{name}.xml'
        file.write_text(vector(make(), False, 100), encoding='utf-8', newline='\n')
        print(file.name, file.stat().st_size)
    for name, make in SPRITES.items():
        file = PLACE / f'ngram_fly_{name}.xml'
        file.write_text(vector(make(), False, 48), encoding='utf-8', newline='\n')
        print(file.name, file.stat().st_size)
    for make in FRAMES:
        for back in (False, True):
            text = vector(make(), back)
            file = PLACE / f'ngram_art_{make.__name__}{"_back" if back else ""}.xml'
            if text:
                file.write_text(text, encoding='utf-8', newline='\n')
            print(file.name, len(text or ''))


if __name__ == '__main__':
    preview(sys.argv[2]) if len(sys.argv) > 2 and sys.argv[1] == 'preview' else write()
