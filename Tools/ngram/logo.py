"""Writes docs/logo.svg, the icon for the README, from the same artwork as the launcher icons."""
import os

import art

defs, body = [], []


def colour(c):
    c = c.lstrip("#")
    return ("#" + c[2:], int(c[:2], 16) / 255) if len(c) == 8 else ("#" + c, 1)


def paint(name, value, alpha):
    if value is None:
        return f' {name}="none"'
    if isinstance(value, str):
        c, a = colour(value)
        return f' {name}="{c}" {name}-opacity="{a * alpha:.3g}"'
    key = f"g{len(defs)}"
    box = 'x1="%s" y1="%s" x2="%s" y2="%s"' if isinstance(value, art.Lin) else 'cx="%s" cy="%s" r="%s"'
    kind = "linearGradient" if isinstance(value, art.Lin) else "radialGradient"
    stops = "".join('<stop offset="%.3g" stop-color="%s" stop-opacity="%.3g"/>' % (i / (len(value.stops) - 1), *colour(c)) for i, c in enumerate(value.stops))
    defs.append(f'<{kind} id="{key}" gradientUnits="userSpaceOnUse" {box % value.box}>{stops}</{kind}>')
    return f' {name}="url(#{key})" {name}-opacity="{alpha}"'


back, front = art.default()
for p in [*back, *front]:
    k, dx, dy = p.group or (1, 0, 0)
    line = f'<path transform="translate({dx} {dy}) scale({k})" d="{p.d}"' + paint("fill", p.fill, p.a) + paint("stroke", p.stroke, p.sa)
    if p.stroke is not None:
        line += f' stroke-width="{p.w}" stroke-linecap="round" stroke-linejoin="round"'
    if p.holes:
        line += ' fill-rule="evenodd"'
    body.append(line + "/>")

out = os.path.join(os.path.dirname(__file__), "..", "..", "docs", "logo.svg")
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, "w", encoding="utf-8", newline="\n") as f:
    f.write('<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72" width="224" height="224">'
            f'<defs>{"".join(defs)}<clipPath id="c"><rect x="18" y="18" width="72" height="72" rx="17"/></clipPath></defs>'
            f'<g clip-path="url(#c)">{"".join(body)}</g></svg>\n')
