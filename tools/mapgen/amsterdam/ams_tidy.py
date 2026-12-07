"""Last pass over the finished town: every front door either opens onto a street you can walk on, or is bricked
up. Street furniture is cleared off the stoops."""
from ams_layout import *  # noqa: F401,F403

# things that may stand in front of a door and can simply go
CLEAR = ('bollard', 'bicycle', 'lamp_post', 'canal_lamp', 'barrel', 'flower_pot', 'lantern', 'composter',
         'water_cauldron', 'cauldron', 'polished_blackstone_wall', 'spruce_fence', 'oak_fence', 'dark_oak_fence')
OPEN = ('air', 'light', 'bulb_string', 'snow')


def _n(w, x, y, z):
    return w.name(w.get(x, y, z)).split(':')[-1].split('[')[0]


def doors(ctx):
    w = ctx['w']
    cleared = bricked = 0
    for h in ctx.get('houses', []) + ctx.get('warehouses', []):
        if 'door_u' not in h or 'frame' not in h:
            continue
        fr, u, base = h['frame'], h['door_u'], h['base']
        # clear furniture from the stoop and the two cells in front of it (lamp posts are three blocks tall)
        for v in (-1, -2, -3):
            for y in range(base + (1 if v == -1 else 0), base + 5):
                x, _, z = fr.pos(u, y, v)
                if _n(w, x, y, z).startswith('potted_') or _n(w, x, y, z) in CLEAR:
                    w.set(x, y, z, 'air')
                    cleared += 1
        # can you stand in front of the door? two clear cells over the stoop and over the pavement beyond
        ok = all(_n(w, *fr.pos(u, y, -1)) in OPEN for y in (base + 1, base + 2))          # over the stoop step
        ok = ok and all(_n(w, *fr.pos(u, y, -2)) in OPEN for y in (base, base + 1))      # the pavement beyond it
        ok = ok and _n(w, *fr.pos(u, base - 1, -2)) not in OPEN + ('water',)
        if ok:
            continue
        # a door onto a wall or a drop: brick it up behind a window, like its neighbours
        wall = None
        for du in (1, -1, 2, -2):
            nm = w.name(fr.get(u + du, base + 1, 1)) if 0 <= u + du < h['W'] else ''
            if nm and 'door' not in nm and 'air' not in nm and 'window' not in nm:
                wall = nm
                break
        wall = wall or 'bricks'
        for y in (base + 1, base + 2):
            fr.set(u, y, 1, wall)
            fr.set(u, y, 0, wall)
        h['door_blocked'] = True
        bricked += 1
    print(f'  tidy: {cleared} blocks cleared from stoops, {bricked} unreachable doors bricked up')


def build(ctx):
    doors(ctx)
