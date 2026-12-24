"""Original artwork for the Ngram launcher icons: shapes on the 108x108 adaptive canvas (18..90 is always visible)."""
import math
import random


class Lin:
    def __init__(s, x1, y1, x2, y2, *stops): s.box, s.stops = (x1, y1, x2, y2), stops


class Rad:
    def __init__(s, x, y, r, *stops): s.box, s.stops = (x, y, r), stops


class P:
    """One path: fill and/or stroke, each a colour or a gradient."""
    def __init__(s, d, fill=None, a=1, stroke=None, w=0, sa=1, holes=False):
        s.d, s.fill, s.a, s.stroke, s.w, s.sa, s.group, s.holes = d, fill, a, stroke, w, sa, None, holes


def n(v): return f"{v:.2f}".rstrip("0").rstrip(".")
def ell(x, y, rx, ry=None):
    ry = ry or rx
    return f"M{n(x - rx)},{n(y)}a{n(rx)},{n(ry)} 0 1,0 {n(2 * rx)},0a{n(rx)},{n(ry)} 0 1,0 {n(-2 * rx)},0z"
def poly(*p, close=True): return "M" + "L".join(f"{n(x)},{n(y)}" for x, y in p) + ("z" if close else "")
def rect(x, y, w, h): return f"M{n(x)},{n(y)}h{n(w)}v{n(h)}h{n(-w)}z"
def rr(x, y, w, h, r):
    return (f"M{n(x + r)},{n(y)}h{n(w - 2 * r)}a{n(r)},{n(r)} 0 0,1 {n(r)},{n(r)}v{n(h - 2 * r)}a{n(r)},{n(r)} 0 0,1 {n(-r)},{n(r)}"
            f"h{n(-(w - 2 * r))}a{n(r)},{n(r)} 0 0,1 {n(-r)},{n(-r)}v{n(-(h - 2 * r))}a{n(r)},{n(r)} 0 0,1 {n(r)},{n(-r)}z")
def tf(points, k, dx, dy): return [(x * k + dx, y * k + dy) for x, y in points]


FULL = "M0,0h108v108h-108z"
def bg(*stops, diag=True): return P(FULL, Lin(12, 12, 96 if diag else 12, 96, *stops))


# ---- the mark: an N that ends in a paper plane taking off ----
def mark(c1="#FFFFFF", c2="#DCE5FF", plane=("#FFFFFF", "#BFD0FF"), k=1.0, dx=0, dy=0, w=10.5, shadow=True):
    q = lambda *p: tf(p, k, 54 - 54 * k + dx, 54 - 54 * k + dy)
    body = poly(*q((37, 73), (37, 43.5), (65, 73), (65, 58)), close=False)
    t, l, c, r = q((80, 27.5), (52.5, 37.5), (63.4, 42.8), (68.6, 54))
    out = []
    if shadow:
        sh = lambda pts: [(x + 1.2 * k, y + 2.6 * k) for x, y in pts]
        out.append(P(poly(*sh(q((37, 73), (37, 43.5), (65, 73), (65, 58))), close=False), stroke="#000000", w=w * k, sa=.16))
        out.append(P(poly(*sh([t, l, c, r])), "#000000", .16, "#000000", 3 * k, .16))
    x1, y1 = q((37, 73))[0]; x2, y2 = q((65, 45))[0]
    out.append(P(body, stroke=Lin(x1, y1, x2, y2, c2, c1), w=w * k))
    out.append(P(poly(t, l, c), plane[0], 1, plane[0], 2.6 * k))
    out.append(P(poly(t, c, r), plane[1], 1, plane[1], 2.6 * k))
    return out


def letter(cx, cy, w, h, s, color, a=1):
    """A plain N centred at cx, cy."""
    x1, x2, y1, y2 = cx - w / 2, cx + w / 2, cy - h / 2, cy + h / 2
    return P(poly((x1, y2), (x1, y1), (x2, y2), (x2, y1), close=False), stroke=color, w=s, sa=a)


def moved(shapes, k, dx, dy):
    """Scales shapes around the canvas centre; used to make room for the letter."""
    for p in shapes:
        p.group = (k, 54 - 54 * k + dx, 54 - 54 * k + dy)
    return shapes


def stars(seed, count, color="#FFFFFF"):
    rnd = random.Random(seed)
    return [P(ell(rnd.uniform(14, 94), rnd.uniform(14, 94), rnd.choice((.5, .7, 1.0, 1.3))), color, rnd.choice((.45, .7, .95))) for _ in range(count)]


def cloud(x, y, k=1.0, a=.95):
    d = "".join(ell(x + dx * k, y + dy * k, r * k) for dx, dy, r in ((-9, 1, 5), (-2, -3, 7.5), (7, 0, 6), (13, 2.5, 3.6)))
    return [P(d, "#FFFFFF", a), P(rr(x - 14 * k, y + .5 * k, 31 * k, 6 * k, 3 * k), "#FFFFFF", a)]


# ---- icons: each returns (background, foreground) ----
def default():
    return [bg("#8B5CFF", "#4F6BFF", "#1FA2FF"), P(ell(34, 26, 46), Rad(34, 26, 46, "#66FFFFFF", "#00FFFFFF"))], mark()


def stonks():
    b = [bg("#0E2A5C", "#0A1530"), P("".join(rect(x, 0, .5, 108) for x in range(9, 108, 9)) + "".join(rect(0, y, 108, .5) for y in range(9, 108, 9)), "#6FB1FF", .22)]
    for i, (h, up) in enumerate(((10, 1), (16, 1), (9, 0), (20, 1), (15, 0), (27, 1), (36, 1))):
        x = 21 + i * 10
        b += [P(rr(x, 88 - h, 6, h + 12, 1.4), "#2FD98B" if up else "#FF5468", .5), P(rect(x + 2.6, 82 - h, .9, 7), "#2FD98B" if up else "#FF5468", .5)]
    line = ((33, 76), (33, 41), (60, 72), (71, 41))
    f = [P(poly(*[(x + 1, y + 2.5) for x, y in line], close=False), stroke="#000000", w=9.5, sa=.3),
         P(poly(*line, close=False), stroke=Lin(30, 78, 76, 34, "#FF7A00", "#FFC23D"), w=9.5),
         P(poly((59.5, 40), (77.5, 24), (84, 47.5)), Lin(60, 46, 80, 26, "#FFB02B", "#FFD767"), 1, "#FFC743", 3)]
    return b, f


def fine():
    b = [bg("#FFB638", "#F2541B", "#A31D12", diag=False)]
    for col, y, h, s in (("#FF7A1A", 60, 30, 3), ("#FFB52E", 72, 24, 8), ("#FFE07A", 82, 16, 5)):
        rnd = random.Random(s); d = f"M0,108V{y}"; x = 0
        while x < 108:
            w = rnd.uniform(12, 18); hh = rnd.uniform(.6, 1) * h
            d += f"C{n(x + w * .1)},{n(y - hh * .3)} {n(x + w * .55)},{n(y - hh * .5)} {n(x + w * .45)},{n(y - hh)}C{n(x + w * .95)},{n(y - hh * .55)} {n(x + w * .8)},{n(y - hh * .2)} {n(x + w)},{n(y)}"
            x += w
        b.append(P(d + "V108z", col, .92))
    f = [P(ell(54, 80, 27, 4.5), "#000000", .3), P(rr(20, 77, 68, 5.5, 2.7), Lin(20, 77, 20, 83, "#8A5A34", "#5B351B")),
         P("M70,50h6a8.5,8.5 0 0,1 0,17h-7", stroke="#E3E8F2", w=4.6),
         P("M33,42h38v24a11,11 0 0,1 -11,11h-16a11,11 0 0,1 -11,-11z", Lin(33, 42, 71, 77, "#FFFFFF", "#D5DCEA")),
         P(ell(52, 42, 19, 4.6), "#E9EEF7"), P(ell(52, 42.4, 16.4, 3.4), Lin(36, 40, 68, 45, "#7B4A2B", "#4A2917")),
         P(ell(39.6, 56, 2.3, 2.9), "#2B2B33"), P(ell(64.4, 56, 2.3, 2.9), "#2B2B33"), P(ell(40.3, 55, .8), "#FFFFFF"), P(ell(65.1, 55, .8), "#FFFFFF"), letter(52, 57, 10.5, 12, 3.8, Lin(46, 64, 58, 50, "#F2541B", "#FF9A2E")),
         P("M45,69q7,5 14,0", stroke="#2B2B33", w=2), P(ell(39, 63, 2.6, 1.6), "#FF8E8E", .6), P(ell(65, 63, 2.6, 1.6), "#FF8E8E", .6)]
    f += [P(f"M{x},35c-4,-4 4,-7 0,-12", stroke="#FFFFFF", w=2.4, sa=.75) for x in (45, 52, 59)]
    return b, f


def goose():
    b = [bg("#BFE6A6", "#6DB06A"), P("M0,78c30,-8 70,-6 108,2V108H0z", "#4E9152")]
    b += [P(f"M{x},{y}q1.5,-5 -1,-8M{x},{y}q2,-4 4.5,-6", stroke="#3B7A42", w=1.3) for x, y in ((24, 88), (82, 87), (34, 93), (70, 94))]
    f = [P(ell(50, 86, 22, 3), "#000000", .2),
         P("M45,74l-2,11h7M56,74l1,11h7", stroke="#F08A24", w=3),
         P("M26,62c-4,-6 -5,-9 -3,-12c6,6 12,4 18,3c8,-2 12,-1 14,-9c1,-6 -1,-10 0,-14c2,-7 13,-8 15,0c1,5 -2,8 -2,13c1,10 5,14 2,23c-3,10 -14,13 -24,12c-10,-1 -17,-8 -20,-16z", Lin(30, 30, 66, 80, "#FFFFFF", "#DCE4EE")),
         P("M33,57c3,13 12,18 22,16c-10,-1 -18,-6 -22,-16z", "#B9C6D6", .8), letter(48.5, 63.5, 13, 13.5, 4.6, Lin(42, 71, 56, 56, "#2F6BFF", "#7B5CFF")),
         P("M68,27.5l12,3.2c1.4,.5 1.3,2 0,2.4l-11,2.4z", Lin(68, 27, 80, 36, "#FFB347", "#EE7B18")),
         P(ell(63.5, 28.6, 1.8), "#20242C"), P(ell(64.1, 28, .6), "#FFFFFF"), P("M60,24.4l5.5,1.8", stroke="#20242C", w=1.5),
         P("M75,34l3.6,-1.2l3.4,10.4l-3.6,1.2z", "#5A3A22"),
         P("M77,44.6l6,-2c5,8 6,17 3.4,25.6c-5,-6 -8,-14 -9.4,-23.6z", Lin(77, 45, 88, 60, "#F7FAFF", "#93A3B8")),
         P("M83,42.6c5,8 6,17 3.4,25.6c-1,-9 -2,-17 -3.4,-25.6z", "#FFFFFF", .8)]
    return b, f


def capybara():
    b = [bg("#BFEDEB", "#4DB6B5", diag=False), P(ell(54, 30, 40), Rad(54, 30, 40, "#99FFFFFF", "#00FFFFFF"))]
    f = [P("M27,56c0,-15 11,-22 28,-22c18,0 27,8 27,22c0,14 -3,34 -27,34s-28,-18 -28,-34z", Lin(30, 34, 78, 86, "#C98F5C", "#8A5632")),
         P(ell(33.5, 39, 5, 5.5), "#8A5632"), P(ell(75, 39, 5, 5.5), "#8A5632"), P(ell(34, 40, 2.6, 3), "#5E3820"), P(ell(74.5, 40, 2.6, 3), "#5E3820"),
         P("M37,64c0,-10 8,-13 17.5,-13s17.5,3 17.5,13c0,11 -7,15 -17.5,15s-17.5,-4 -17.5,-15z", Lin(40, 50, 68, 80, "#A86E42", "#74462A")),
         P("M36,52q4,-3 8,0M65,52q4,-3 8,0", stroke="#2A1810", w=2.4),
         P(ell(48.5, 59, 2.4, 1.9), "#2A1810"), P(ell(60.5, 59, 2.4, 1.9), "#2A1810"), P("M54.5,65v4.5q-4,3.4 -7.5,.6M54.5,69.5q4,3.4 7.5,.6", stroke="#2A1810", w=1.6),
         P(ell(55, 29.5, 15), Rad(49, 22, 24, "#FFC861", "#F07A13")), P(ell(46.5, 21.5, 3, 1.7), "#FFFFFF", .5), P(ell(55, 15.4, 1.3), "#6B8E23"), letter(55, 30.500, 11.500, 12.500, 4.200, "#FFFFFF"),
         P("M55,15.600c3,-5.400 8,-5 10,-3.400c-2,4 -6,5 -10,3.400z", Lin(55, 11, 66, 17, "#8FD14F", "#3E8E41")),
         P("M0,82c9,-4 18,4 27,0s18,4 27,0s18,4 27,0s18,4 27,0V108H0z", "#E9FFFF", .55), P("M0,87c9,-4 18,4 27,0s18,4 27,0s18,4 27,0s18,4 27,0V108H0z", "#2C9A9C", .9)]
    f += [P(f"M{x},{y}c-3,-3 3,-6 0,-10", stroke="#FFFFFF", w=2, sa=.65) for x, y in ((24, 70), (86, 68), (22, 46))]
    for p in f[:14] + f[-3:]:
        p.group = (1, 0, 5)
    for p in f[14:19]:
        p.group = (1, 0, 5.5)
    return b, f


def shiba():
    b = [bg("#FFE59A", "#F6B64A"), P(ell(54, 54, 44), Rad(54, 54, 44, "#80FFFFFF", "#00FFFFFF"))]
    f = [P("M29,46L31.5,22.5c.3,-2 2.4,-2.6 3.8,-1.2L49,35M79,46L76.5,22.5c-.3,-2 -2.4,-2.6 -3.8,-1.2L59,35", Lin(29, 22, 79, 46, "#E09A45", "#C67A2A")),
         P("M34,38l1.2,-10.5l8,8.5zM74,38l-1.2,-10.5l-8,8.5z", "#7A4A28", .75),
         P("M25,58c0,-18 13,-26 29,-26s29,8 29,26c0,17 -12,28 -29,28s-29,-11 -29,-28z", Lin(28, 32, 80, 86, "#F0B25E", "#D08433")),
         P("M29,64c2,-8 9,-8 14,-8c4,0 7,-4 11,-4s7,4 11,4c5,0 12,0 14,8c-2,13 -12,22 -25,22s-23,-9 -25,-22z", Lin(54, 52, 54, 86, "#FFFFFF", "#F3E3CC")),
         P(ell(41, 44, 3.2, 2.1), "#FFF3DD"), P(ell(67, 44, 3.2, 2.1), "#FFF3DD"),
         letter(54, 41.500, 9.500, 11, 3.800, "#FFFFFF"), P(ell(43, 52, 4.4, 4), "#FFFFFF"), P(ell(65, 52, 4.4, 4), "#FFFFFF"), P(ell(45, 52.4, 3), "#2A1B12"), P(ell(67, 52.4, 3), "#2A1B12"), P(ell(46, 51.2, 1), "#FFFFFF"), P(ell(68, 51.2, 1), "#FFFFFF"),
         P("M49.6,62c0,-2.4 8.8,-2.4 8.8,0c0,3 -3,4.6 -4.4,4.6s-4.4,-1.6 -4.4,-4.6z", "#2A1B12"), P(ell(52.6, 61.8, 1.2, .7), "#FFFFFF", .6),
         P("M54,66.5v3.5M45,69q4.5,5 9,1q4.5,4 9,-1", stroke="#2A1B12", w=2), P("M50.6,73.4h6.8c0,8 -6.8,8 -6.8,0z", "#F0707C")]
    f += [P(ell(x, 65, 3.4, 2), "#FF9E8A", .45) for x in (36, 72)]
    return b, f


def banana():
    b = [bg("#FBFAF6", "#E2DED3"), P(rect(0, 92, 108, 16), "#CFC9BA"), P(rect(0, 91, 108, 1.4), "#B8B1A0")]
    f = []
    tape = lambda x: [P(rr(x + 1.2, 28.4, 12, 52, .6), "#000000", .14), P(poly(*[(x + (i % 2) * 1.5 + (i * 2 if i < 7 else 0), 26 - (i % 2) * 1.6) for i in range(7)], (x + 12, 78), *[(x + 12 - i * 2, 78 + (i % 2) * 1.6) for i in range(7)]), Lin(x, 26, x + 12, 78, "#F2F5F9", "#B4BDC9")),
                      P(rect(x + 2, 28, 1.8, 48), "#FFFFFF", .8), P(rect(x + 8.6, 28, .8, 48), "#8D97A5", .5)]
    fruit = "M30.5,31.500c1,-2 3.500,-3.500 6,-2.500c3,15 14,27 33,34.500c4,1.700 7,4 8.500,7.500c.6,1.500 0,3 -1.600,3.700l-2.400,.8C52,77 30,58 30.500,31.500z"
    f += [P(fruit, "#000000", .16)] + tape(28) + tape(68)
    f[0].group = (1, 1.4, 3)
    f += [P(fruit, Lin(40, 66, 58, 46, "#EFA91A", "#FFE763")), P("M34,33c2,18 16,34 39,40", stroke="#C98512", w=1.500, sa=.7),
          P("M30.700,31.500l-1.500,-6.500l5,-1.500l2.300,5.500z", "#7A5A1E"), P("M76.500,68.500l3.600,2.500l-1.800,4.200l-4.300,.3z", "#6B4B18"),
          P(poly((27, 40), (41, 36), (42, 41), (28, 45)), "#E9EDF3", .92), P(poly((67, 66), (81, 62), (82, 67), (68, 71)), "#E9EDF3", .92)]
    return b, f


def vaporwave():
    b = [P(FULL, Lin(54, 14, 54, 70, "#2B0B57", "#A32A9E", "#FF7AB8")), *stars(4, 16)]
    sun = [P(ell(54, 50, 24), Lin(54, 26, 54, 74, "#FFF27A", "#FF9A4D", "#FF3D93"))]
    b += sun + [P(rect(28, y, 52, h), "#D24BA3") for y, h in ((49, 1.3), (54, 1.9), (59.4, 2.6))]
    b.append(P(rect(0, 66, 108, 42), Lin(54, 66, 54, 100, "#3A0B6B", "#14032E")))
    b.append(P("".join(f"M54,66L{x},108" for x in range(-108, 220, 18)) + "".join(f"M0,{n(66 + 2.2 * i ** 1.75)}H108" for i in range(1, 7)) + "M0,66H108", stroke="#35F0FF", w=.9, sa=.85))
    return b, mark("#FFFFFF", "#9BF6FF", ("#FFFFFF", "#FF9BD8"), .92, 0, 3)


def bsod():
    b = [bg("#0A84E0", "#0063B8")]
    f = [P(ell(28, 32, 3.300), "#FFFFFF"), P(ell(28, 46, 3.300), "#FFFFFF"), P("M43,24.500c-8.500,7 -8.500,22 0,29", stroke="#FFFFFF", w=5),
         P(rr(25, 66, 14, 2.600, 1.300), "#FFFFFF", .9), P(rr(25, 72, 11, 2.600, 1.300), "#FFFFFF", .6), P(rr(25, 78, 13, 2.600, 1.300), "#FFFFFF", .6)]
    f.append(P(rr(44, 42, 42, 42, 3), "#FFFFFF"))
    code = ["110000011", "111000011", "111100011", "110110011", "110011011", "110001111", "110000111", "110000011", "110000011"]
    f.append(P("".join(rect(47 + c * 4, 45 + r * 4, 4.05, 4.05) for r, row in enumerate(code) for c, v in enumerate(row) if v == "1"), "#0063B8"))
    f.append(P("".join(rect(47 + c * 4 + 1, 45 + r * 4 + 1, 2, 2) for r, c in ((0, 4), (0, 6), (1, 5), (7, 3), (8, 4), (8, 6), (6, 3), (3, 6), (5, 3))), "#0063B8", .55))
    return b, f


def missing():
    s = 13.5
    d = "".join(rect(x * s, y * s, s, s) for y in range(8) for x in range(8) if (x + y) % 2)
    return [P(FULL, "#0B0B0B"), P(d, "#FF00DC")], mark("#FFFFFF", "#FFFFFF", ("#FFFFFF", "#D8D8D8"), 1.02, w=11.5) 


def matrix():
    rnd = random.Random(11); b = [P(FULL, "#020A05")]
    for col in range(16):
        x = 5 + col * 6.5; head = rnd.randint(4, 15)
        for row in range(17):
            fade = 1 - (head - row) / 11
            if row > head or fade <= .05: continue
            y = 3 + row * 6.4; g = ""
            for _ in range(3):
                a, c = rnd.choice(((0, 0), (0, 2), (0, 4), (1.5, 0))), rnd.random()
                g += rect(x + a[0], y + a[1], 3.4 if c < .55 else 1, 1 if c < .55 else 3.8)
            b.append(P(g, "#D6FFE4" if row == head else "#16E06B", 1 if row == head else round(.75 * fade, 2)))
    b.append(P(ell(54, 54, 40), Rad(54, 54, 40, "#E6020A05", "#00020A05")))
    return b, mark("#7CFFB0", "#10C060", ("#E8FFF1", "#5CF59B"))


def rainbow():
    b = [bg("#12326B", "#071533"), *stars(9, 26)]
    colors = ("#FF4D5A", "#FF9F2E", "#FFE14A", "#46D96B", "#3FA9FF", "#9B6BFF")
    f = mark(plane=("#FFFFFF", "#C9D9FA"), k=1.06, dy=1)
    f[2].stroke = Lin(33, 34, 66, 78, *colors)
    f += [P(ell(66.500, 34.800, 1.500), "#26324D"), P(ell(73.200, 32, 1.500), "#26324D"), P("M69,37.300q2.200,.9 3.400,-1.500", stroke="#26324D", w=1.300), P(ell(63.800, 38, 1.600, 1), "#FF8FB1", .9)]
    for x, y, c in ((24, 30, colors[2]), (86, 66, colors[4]), (26, 84, colors[0]), (80, 82, colors[3])):
        f.append(P(poly((x, y - 4), (x + 1, y - 1), (x + 4, y), (x + 1, y + 1), (x, y + 4), (x - 1, y + 1), (x - 4, y), (x - 1, y - 1)), c))
    return b, f


def block():
    rnd = random.Random(21); s = 6; tiles = {}
    for y in range(18):
        for x in range(18):
            edge = 7 + (1 if (x * 7 + 3) % 5 in (0, 3) else 0) + (1 if x % 7 == 2 else 0)
            col = rnd.choice(("#6DBB45", "#5DA83A", "#7CCB52", "#549A34")) if y < edge else rnd.choice(("#8A5F3F", "#7A5236", "#966A48", "#6C472E"))
            tiles[col] = tiles.get(col, "") + rect(x * s, y * s, s + .05, s + .05)
    b = [P(d, c) for c, d in tiles.items()]
    cells = lambda ox, oy: "".join(rect(30 + c * 6 + ox, 33 + r * 6 + oy, 6.05, 6.05) for r, row in enumerate(["1100001", "1110001", "1111001", "1101101", "1100111", "1100011", "1100001"]) for c, v in enumerate(row + "1") if v == "1")
    return b, [P(cells(2, 2.4), "#000000", .35), P(cells(0, 0), "#FFFFFF"), P("".join(rect(30 + c * 6, 69, 6.05, 6.05) for c in (0, 1, 6, 7)), "#C9D3DD")]


def bread():
    b = [bg("#8FD8FF", "#4A9FE0"), P("".join(ell(x, y, 2) for x, y in ((22, 28), (86, 34), (26, 84), (84, 82), (54, 16))), "#FFFFFF", .5)]
    crust = "M26,46c-7,-11 2,-23 17,-22h22c15,-1 24,11 17,22c-3,4 -3,6 -3,9v24c0,4 -3,7 -7,7H36c-4,0 -7,-3 -7,-7V55c0,-3 0,-5 -3,-9z"
    crumb = "M31.5,44c-5,-8 2,-15.500 12,-15h21c10,-.5 17,7 12,15c-2.600,4 -2.500,7 -2.500,10v23c0,2.600 -1.500,4 -4,4H38c-2.500,0 -4,-1.400 -4,-4V54c0,-3 .1,-6 -2.500,-10z"
    f = [P("M27,49c-7,-11 2,-23 17,-22h22c15,-1 24,11 17,22c-3,4 -3,6 -3,9v24c0,4 -3,7 -7,7H37c-4,0 -7,-3 -7,-7z", "#000000", .16),
         P(crust, Lin(30, 24, 76, 86, "#D98F45", "#A85F24")), P(crumb, Lin(36, 28, 70, 82, "#FFEBC4", "#F6D596")),
         P("M38,50l1.500,-13.500l9,6.500h11l9,-6.500L70,50c3,14 -4,23 -16,23s-19,-9 -16,-23z", Lin(40, 38, 66, 74, "#8E96A6", "#5E6675")),
         P("M41,45l.8,-5l4,3zM67,45l-.8,-5l-4,3z", "#F2A7B5"), letter(54, 45.800, 7.600, 8.200, 3, "#2A303C"),
         P(ell(46.5, 56, 4.4, 4.800), "#FFE66B"), P(ell(61.5, 56, 4.4, 4.800), "#FFE66B"), P(ell(46.8, 56, 2.300, 3.900), "#1E222B"), P(ell(61.2, 56, 2.300, 3.900), "#1E222B"), P(ell(47.5, 54.300, 1), "#FFFFFF"), P(ell(61.9, 54.300, 1), "#FFFFFF"),
         P("M51.800,61.500h4.400l-2.200,2.500z", "#F2A7B5"), P("M54,64.300q-3,3.400 -5.500,1M54,64.300q3,3.400 5.500,1", stroke="#1E222B", w=1.400),
         P("M41,62l-8,-1.500M41,65l-7.500,1.500M67,62l8,-1.500M67,65l7.500,1.500", stroke="#FFFFFF", w=1, sa=.9)]
    return b, f


def bliss():
    b = [P(FULL, Lin(54, 14, 54, 66, "#2E7BE6", "#8CC6FF")), *cloud(36, 32, .8), *cloud(80, 46, .6, .85), *cloud(18, 52, .55, .8),
         P("M0,70c26,-16 54,-10 108,-20V108H0z", Lin(10, 58, 90, 100, "#A6D64A", "#4C9A2A")), P("M0,86c36,-20 70,-8 108,-10V108H0z", Lin(20, 72, 90, 104, "#7CC23A", "#2F7D22"))]
    return b, mark("#FFFFFF", "#E6F3FF", ("#FFFFFF", "#C2DCFF"), .92)


def loading():
    b = [bg("#23263A", "#12131E")]
    R = 27; a = math.radians(-90 + 360 * .955); x, y = 54 + R * math.cos(a), 54 + R * math.sin(a)
    f = [P(ell(54, 54, R), stroke="#FFFFFF", w=7, sa=.12), P(f"M54,{54 - R}A{R},{R} 0 1,1 {n(x)},{n(y)}", stroke=Lin(27, 80, 81, 28, "#4F7BFF", "#A45CFF", "#FF6BC1"), w=7)]
    f.append(letter(54, 48.500, 17, 18, 6.500, "#FFFFFF"))
    nine = lambda x: f"M{n(x + 3)},64.500a2.300,2.300 0 1,0 -4.600,0a2.300,2.300 0 1,0 4.600,0c0,3.300 -1,4.800 -3.400,5.700"
    f += [P(nine(46.500) + nine(53.700), stroke="#C9B6FF", w=1.700), P(ell(60, 64, 1) + ell(64.600, 69, 1), stroke="#C9B6FF", w=1.200), P("M64.800,62.800l-5,7.400", stroke="#C9B6FF", w=1.300)]
    return b, f


def cassette():
    b = [bg("#FFCF5C", "#FF6F61"), *[P(f"M{-20 + i * 16},108L{40 + i * 16},0", stroke="#FFFFFF", w=5, sa=.12) for i in range(8)]]
    f = [P(rr(23, 31, 64, 52, 5), "#000000", .2), P(rr(21, 27, 66, 52, 5), Lin(21, 27, 87, 79, "#3A3F55", "#1D2030")), P(rr(26, 32, 56, 35, 3), "#FFF6E3")]
    f += [P(rect(26, y, 56, h), c) for y, h, c in ((37, 3.200, "#FF6F61"), (41.500, 3.200, "#FFB347"), (46, 3.200, "#4DB6B5"))]
    f += [P(rr(43.500, 33.500, 21, 18, 3), "#FFF6E3"), letter(54, 42.500, 11.500, 12, 4.600, "#E8357A"), P(rr(36, 53, 36, 11.500, 5.700), "#1D2030")]
    for cx in (43, 65):
        f += [P(ell(cx, 58.700, 4.300), "#FFFFFF"), P("".join(poly((cx, 58.7), (cx + 5 * math.cos(t - .22), 58.7 + 5 * math.sin(t - .22)), (cx + 5 * math.cos(t + .22), 58.7 + 5 * math.sin(t + .22))) for t in [k * math.pi / 3 for k in range(6)]), "#1D2030"), P(ell(cx, 58.700, 1.500), "#FFFFFF")]
    f += [P(poly((33, 79), (36, 70), (72, 70), (75, 79)), "#4A506B"), P(ell(43, 75, 1.400), "#1D2030"), P(ell(65, 75, 1.400), "#1D2030"),
          *[P(ell(x, y, 1.100), "#8A90A8") for x, y in ((24.4, 30.4), (83.6, 30.4), (24.4, 75.600), (83.6, 75.600))]]
    return b, f


def cool():
    b = [bg("#FF8A5C", "#E8357A"), P("".join(poly((54, 54), (54 + 90 * math.cos(math.radians(a)), 54 + 90 * math.sin(math.radians(a))), (54 + 90 * math.cos(math.radians(a + 11)), 54 + 90 * math.sin(math.radians(a + 11)))) for a in range(0, 360, 22)), "#FFFFFF", .13)]
    f = [P("M28,60L30,29.500c.2,-2 2.300,-2.700 3.700,-1.300L45,38h18l11.300,-9.800c1.400,-1.400 3.500,-.7 3.700,1.300L80,60c0,15 -11,25 -26,25S28,75 28,60z", Lin(30, 30, 78, 84, "#4A4F63", "#1F2230")),
         P("M33.500,42l.8,-8.500l7,6.300zM74.500,42l-.8,-8.500l-7,6.300z", "#F29BB0"),
         P("M44,72q5,5 10,.5q5,4.500 10,-.5", stroke="#FFFFFF", w=2), P("M51.500,66.500h5l-2.500,3z", "#F29BB0"),
         P("M38,68l-13,-2M38,71l-12,3M70,68l13,-2M70,71l12,3", stroke="#FFFFFF", w=1.200, sa=.75)]
    u = 3.1; ox, oy = 54 - 9.5 * u, 45.5
    rows = ["1111111111111111111", "0111111110111111110", "0111111110111111110", "0011111100011111100", "0001111000001111000"]
    f.append(P("".join(rect(ox + c * u, oy + r * u, u + .05, u + .05) for r, row in enumerate(rows) for c, v in enumerate(row) if v == "1"), "#0A0A0A"))
    f.append(P("".join(rect(ox + c * u, oy + r * u, u + .05, u + .05) for r, c in ((1, 2), (1, 4), (2, 3), (2, 5), (1, 11), (1, 13), (2, 12), (2, 14))), "#FFFFFF"))
    moved(f, .84, 0, -10)
    f = [P("M22,96c2,-18 14,-24 32,-24s30,6 32,24z", Lin(30, 72, 78, 96, "#3A3F52", "#191C29"))] + f
    f += [P("M36,69c2,9 9,13 18,13s16,-4 18,-13", stroke="#D9971A", w=3.600), P("M36,69c2,9 9,13 18,13s16,-4 18,-13", stroke="#FFE38A", w=1.500),
          P(ell(54, 80.500, 10), Lin(46, 72, 62, 90, "#FFE993", "#D98F14")), P(ell(54, 80.500, 8), Lin(46, 74, 62, 88, "#F5B52E", "#FFD866")), letter(54, 80.500, 7, 7.600, 3, "#6B3F00")]
    return b, f


def gold():
    b = [bg("#3A3020", "#0E0B06"), P(ell(54, 54, 46), Rad(54, 54, 46, "#66FFC94D", "#00FFC94D")), *stars(15, 14, "#FFD873")]
    return b, mark("#FFF1B8", "#C98A1B", ("#FFF7D1", "#E3A92F"))


def midnight():
    b = [bg("#1C2350", "#05060F"), *stars(3, 30), P("M78,20a13,13 0 1,0 11,18a10.500,10.500 0 0,1 -11,-18z", "#FFF3C4")]
    return b, mark("#C9D4FF", "#6C7BFF", ("#FFFFFF", "#93A3FF"), .95, -3, 4)


def monet():
    return [P(FULL, "@color/ic_background_monet")], mark("@color/ic_foreground_monet", "@color/ic_foreground_monet", ("@color/ic_foreground_monet", "@color/ic_foreground_monet"), shadow=False)


# ---- single-colour layers for themed icons (Android 13+): only opacity matters ----
W = "#FFFFFF"


def cut(cx, cy, w, h, s):
    """Outline of a solid N, used as a hole."""
    l, rt, t, b, k = cx - w / 2, cx + w / 2, cy - h / 2, cy + h / 2, s * 1.35
    return poly((l, b), (l, t), (l + s, t), (rt - s, b - k), (rt - s, t), (rt, t), (rt, b), (rt - s, b), (l + s, t + k), (l + s, b))


def solid(d): return P(d, W, holes=True)
def line(d, w): return P(d, stroke=W, w=w)


def mono_mark():
    m = mark(W, W, (W, W), .92, shadow=False)
    m[2].a = m[2].sa = .55
    return [P(m[0].d, stroke=W, w=m[0].w), m[1], m[2]]


def mono_stonks():
    return [line(poly((35, 75), (35, 42), (59, 71), (69, 43), close=False), 9), P(poly((59.5, 41), (75, 27), (80.500, 47)), W, 1, W, 3)]


def mono_fine():
    return [solid("M33,42h38v24a11,11 0 0,1 -11,11h-16a11,11 0 0,1 -11,-11z" + ell(39.4, 55, 2.1, 2.7) + ell(64.6, 55, 2.1, 2.7) + cut(52, 57, 12, 14, 3.6)),
            line("M73.500,50h3a8,8 0 0,1 0,16h-3.500", 4.2), *[line(f"M{x},36c-4,-4 4,-6 0,-10", 2.600) for x in (45, 52, 59)]]


def mono_goose():
    body = "M26,62c-4,-6 -5,-9 -3,-12c6,6 12,4 18,3c8,-2 12,-1 14,-9c1,-6 -1,-10 0,-14c2,-7 13,-8 15,0c1,5 -2,8 -2,13c1,10 5,14 2,23c-3,10 -14,13 -24,12c-10,-1 -17,-8 -20,-16z"
    return moved([solid(body + ell(63.5, 29, 1.900) + cut(48.5, 63, 15, 16, 4.200)), P("M71.500,28.500l9,2.200c1.400,.500 1.300,2 0,2.400l-9,2.200z", W), line("M45,79v6h5M57,79v6h5", 3),
                  P("M76,38l3.400,-1.100l1.700,5.200l-3.400,1.100z", W), P("M78.500,45.500l5,-1.700c4,7 5,15 3,23c-4.500,-5.500 -7,-13 -8,-21.300z", W)], .92, 0, 0)


def mono_capybara():
    head = "M27,60c0,-10 5,-16 14,-19c3,5 8,8 14,8s11,-3 14,-8c9,3 13,9 13,19c0,12 -2,26 -7,30H34c-5,-4 -7,-18 -7,-30z"
    eyes = "M35,57q5,-6 10,0q-5,-2.500 -10,0zM64,57q5,-6 10,0q-5,-2.500 -10,0z"
    return moved([solid(ell(55, 31, 14.500) + cut(55, 31.500, 13, 14, 3.700)), P(ell(35, 43, 5.500) + ell(75, 43, 5.500), W), solid(head + eyes + ell(48.500, 66, 2.500, 2) + ell(60.500, 66, 2.500, 2) + rr(46, 74, 17, 2.600, 1.300))], .92, 0, 1)


def mono_shiba():
    head = "M25,58c0,-18 13,-26 29,-26s29,8 29,26c0,17 -12,28 -29,28s-29,-11 -29,-28z"
    return moved([solid(head + cut(54, 45, 13, 14, 3.700) + ell(42, 55, 3, 3.600) + ell(66, 55, 3, 3.600) + "M49,64c0,-2.500 10,-2.500 10,0c0,3 -3.500,5 -5,5s-5,-2 -5,-5z" + rr(47, 74, 14, 2.600, 1.300)),
                  P("M29,43L31.500,22.500c.3,-2 2.400,-2.600 3.800,-1.200L46,32C38,33.500 32,37.500 29,43zM79,43L76.500,22.500c-.3,-2 -2.400,-2.600 -3.800,-1.200L62,32C70,33.500 76,37.500 79,43z", W)], .9, 0, 0)


def mono_cool():
    head = "M28,60L30,29.500c.2,-2 2.300,-2.700 3.700,-1.300L45,38h18l11.300,-9.800c1.400,-1.400 3.500,-.7 3.700,1.300L80,60c0,15 -11,25 -26,25S28,75 28,60z"
    glasses = "M26,47h56v4h-3v6h-3v4H61v-4h-3v-6h-8v6h-3v4H32v-4h-3v-6h-3z"
    cat = moved([solid(head + glasses + rr(46, 71, 16, 2.800, 1.400))], .8, 0, -11)
    return cat + [solid(ell(54, 78.500, 11) + cut(54, 78.500, 10, 11, 3))]


def mono_bread():
    crust = "M26,46c-7,-11 2,-23 17,-22h22c15,-1 24,11 17,22c-3,4 -3,6 -3,9v24c0,4 -3,7 -7,7H36c-4,0 -7,-3 -7,-7V55c0,-3 0,-5 -3,-9z"
    crumb = "M31.5,44c-5,-8 2,-15.500 12,-15h21c10,-.5 17,7 12,15c-2.600,4 -2.500,7 -2.500,10v23c0,2.600 -1.500,4 -4,4H38c-2.500,0 -4,-1.400 -4,-4V54c0,-3 .1,-6 -2.500,-10z"
    cat = "M37,52l1.500,-16l9.500,6.500h12l9.500,-6.500L71,52c3,14 -4,23 -17,23s-20,-9 -17,-23z"
    return moved([solid(crust + crumb), solid(cat + cut(54, 49, 9.500, 10, 2.800) + ell(46, 59, 3, 3.600) + ell(62, 59, 3, 3.600) + "M51.500,65h5l-2.500,3z")], .9, 0, 0)


def mono_banana():
    return moved([P(rr(28, 28, 11, 50, 1.500), W, .6), P(rr(69, 28, 11, 50, 1.500), W, .6),
                  P("M30.500,31.500l-1.500,-6.500l5,-1.500l2.300,5.500c3,15 14,27 33,34.500c4,1.700 7,4 8.500,7.500l2,1.500l-1.800,3l-5,.5C52,77 30,58 30.500,31.500z", W)], .94, 0, 0)


def mono_loading():
    b, f = loading()
    return [line(f[1].d, 7), letter(54, 54, 18, 20, 7, W)]


def mono_bsod():
    rows = ["110000011", "111000011", "111100011", "110110011", "110011011", "110001111", "110000111", "110000011", "110000011"]
    return moved([solid(rr(44, 40, 42, 42, 3) + cut(65, 61, 30, 32, 8)), P(ell(29, 34, 3.600) + ell(29, 50, 3.600), W), line("M43,24c-7,5 -9,13 -7,22", 5)], .92, -1, 1)


def mono_block():
    b, f = block()
    return [P(f[1].d, W)]


def mono_cassette():
    shell = rr(21, 27, 66, 52, 5) + rr(27, 33, 54, 34, 2.500)
    return moved([solid(shell), letter(54, 43, 12.500, 12, 4.600, W), solid(rr(35, 53, 38, 11, 5.500) + ell(43, 58.500, 3) + ell(65, 58.500, 3)), P(rect(31, 38, 10, 3) + rect(31, 44, 10, 3) + rect(67, 38, 10, 3) + rect(67, 44, 10, 3), W, .6)], .9, 0, 1)


MONO = dict(stonks=mono_stonks, fine=mono_fine, goose=mono_goose, capybara=mono_capybara, shiba=mono_shiba, cool=mono_cool, bread=mono_bread,
            banana=mono_banana, loading=mono_loading, bsod=mono_bsod, block=mono_block, cassette=mono_cassette)


# id, English, Russian, Ukrainian, artwork
ICONS = [
    ("default", "Ngram", "Ngram", "Ngram", default),
    ("monet", "Material You", "Material You", "Material You", monet),
    ("stonks", "Stonks", "Стонкс", "Стонкс", stonks),
    ("fine", "Everything is fine", "Всё нормально", "Усе нормально", fine),
    ("goose", "Goose with a knife", "Гусь с ножом", "Гусак з ножем", goose),
    ("capybara", "Capybara", "Капибара", "Капібара", capybara),
    ("shiba", "Much wow", "Вау, такой мессенджер", "Вау, такий месенджер", shiba),
    ("cool", "Deal with it", "Смирись", "Змирися", cool),
    ("bread", "Cat in bread", "Кот в хлебе", "Кіт у хлібі", bread),
    ("banana", "Modern art", "Современное искусство", "Сучасне мистецтво", banana),
    ("rainbow", "Rainbow flight", "Радужный полёт", "Райдужний політ", rainbow),
    ("loading", "99%", "99 %", "99 %", loading),
    ("bsod", "Blue screen", "Синий экран", "Синій екран", bsod),
    ("missing", "Missing texture", "Текстура не найдена", "Текстуру не знайдено", missing),
    ("matrix", "Digital rain", "Цифровой дождь", "Цифровий дощ", matrix),
    ("block", "Pixel block", "Пиксельный блок", "Піксельний блок", block),
    ("bliss", "Green hill", "Зелёный холм", "Зелений пагорб", bliss),
    ("vaporwave", "Vaporwave", "Вейпорвейв", "Вейпорвейв", vaporwave),
    ("cassette", "Mixtape", "Кассета", "Касета", cassette),
    ("midnight", "Midnight", "Полночь", "Північ", midnight),
    ("gold", "Gold", "Золото", "Золото", gold),
]
