# Matita logo in 3D: a lowercase "m" whose last stroke is a sharpened pencil.
# Renders the layers of the icon on the 108 dp adaptive canvas (the centre 72 dp are what a launcher shows).
# Original artwork for this project (GPL-3.0-or-later).
# usage: blender -b -P logo3d.py -- <out dir> [size] [samples]
#   letter.png  the letter alone, transparent      shade.png  the wall with the letter's shadow
#   wall.png    the wall alone                      (make_logo.py turns them into the app's files)
import bpy, math, sys
from mathutils import Vector

args = sys.argv[sys.argv.index("--") + 1:]
OUT = args[0]
SIZE = int(args[1]) if len(args) > 1 else 1536
SAMPLES = int(args[2]) if len(args) > 2 else 256

bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene


def rgb(h):
    c = [int(h[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    return tuple(x / 12.92 if x <= .04045 else ((x + .055) / 1.055) ** 2.4 for x in c) + (1,)


L = dict(body="#FBFCFF", wall="#2744DC", lead="#FFB21A", wood="#F7C68C", rough=.30, tilt=(8, 22))


def mat(name, color, rough=.3, coat=.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = rgb(color)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Coat Weight"].default_value = coat
    b.inputs["Coat Roughness"].default_value = .08
    return m


R = .30          # half the thickness of a stroke
H = 1.32          # where the arches start
BOT = R           # round feet rest at z = 0
PEN = .56         # where the sharpened cone starts
TIP = -.34        # the point goes below the feet

def tube(points):
    cu = bpy.data.curves.new("t", "CURVE"); cu.dimensions = "3D"
    s = cu.splines.new("POLY"); s.points.add(len(points) - 1)
    for p, (x, z) in zip(s.points, points): p.co = (x, 0, z, 1)
    cu.bevel_depth = R; cu.bevel_resolution = 16; cu.use_fill_caps = True
    o = bpy.data.objects.new("t", cu); sc.collection.objects.link(o)
    return o


def arch(x0, n=48):
    return [(x0 + .5 - .5 * math.cos(math.pi * i / n), H + .5 * math.sin(math.pi * i / n)) for i in range(n + 1)]


parts = [tube([(-1, BOT)] + arch(-1) + [(0, BOT)]), tube([(0, BOT)] + arch(0) + [(1, PEN + .25)])]
def lathe(profile, seg=192):
    vs, fs = [], []
    for r, z in profile:
        vs += [(1 + r * math.cos(2 * math.pi * k / seg), r * math.sin(2 * math.pi * k / seg), z) for k in range(seg)]
    for i in range(len(profile) - 1):
        for k in range(seg):
            a, b = i * seg + k, i * seg + (k + 1) % seg
            fs.append((a, b, b + seg, a + seg))
    fs.append(tuple(range((len(profile) - 1) * seg, len(profile) * seg)))
    me = bpy.data.meshes.new("pen"); me.from_pydata(vs, [], fs); me.update()
    for p in me.polygons: p.use_smooth = True
    o = bpy.data.objects.new("pen", me); sc.collection.objects.link(o); return o


tipr = .045
prof = [(.001, PEN + .4), (R, PEN + .4), (R, PEN)]
N = 90
for i in range(1, N + 1):
    t = i / N; prof.append((R + (tipr - R) * t, PEN + (TIP + tipr - PEN) * t))
for i in range(1, 13):
    a = math.pi / 2 * i / 12; prof.append((max(tipr * math.cos(a), .001), TIP + tipr - tipr * math.sin(a)))
parts.append(lathe(prof))

for x in (-1, 0):
    bpy.ops.mesh.primitive_uv_sphere_add(radius=R, location=(x, 0, BOT), segments=64, ring_count=32)
    parts.append(bpy.context.object)
bpy.ops.object.select_all(action="DESELECT")
for o in parts: o.select_set(True)
bpy.context.view_layer.objects.active = parts[0]
bpy.ops.object.convert(target="MESH"); bpy.ops.object.join()
body = bpy.context.object
# One continuous skin, pencil included: strokes melt into each other and no joint shows.
rm = body.modifiers.new("r", "REMESH"); rm.mode = "VOXEL"; rm.voxel_size = .009; rm.use_smooth_shade = True
sm = body.modifiers.new("s", "CORRECTIVE_SMOOTH"); sm.iterations = 10; sm.use_only_smooth = True


# --- one material: lacquer everywhere but on the sharpened wood and lead ---
pm = bpy.data.materials.new("pen"); pm.use_nodes = True
nt = pm.node_tree; nd, lk = nt.nodes, nt.links
bs = nd["Principled BSDF"]
geo = nd.new("ShaderNodeNewGeometry"); sep = nd.new("ShaderNodeSeparateXYZ"); lk.new(geo.outputs["Position"], sep.inputs[0])


def m(op, a, b=None):
    n = nd.new("ShaderNodeMath"); n.operation = op
    for i, v in enumerate((a, b)):
        if v is None: continue
        if isinstance(v, (int, float)): n.inputs[i].default_value = v
        else: lk.new(v, n.inputs[i])
    return n.outputs[0]


ang = m("ARCTAN2", sep.outputs["Y"], m("SUBTRACT", sep.outputs["X"], 1.0))
scallop = m("ABSOLUTE", m("SINE", m("MULTIPLY", ang, 3.0)))        # six facets, as on a real pencil
edge = m("SUBTRACT", PEN - .02, m("MULTIPLY", scallop, .17))
last = m("GREATER_THAN", sep.outputs["X"], .6)                     # only the last stroke is a pencil
paint = m("MAXIMUM", m("GREATER_THAN", sep.outputs["Z"], edge), m("SUBTRACT", 1.0, last))
lead = m("MULTIPLY", last, m("LESS_THAN", sep.outputs["Z"], TIP + .33))


def mix(f, a, b):
    n = nd.new("ShaderNodeMix"); n.data_type = "RGBA"
    lk.new(f, n.inputs["Factor"])
    for s, v in ((n.inputs[6], a), (n.inputs[7], b)):
        if isinstance(v, tuple): s.default_value = v
        else: lk.new(v, s)
    return n.outputs[2]


colour = mix(lead, mix(paint, rgb(L["wood"]), rgb(L["body"])), rgb(L["lead"]))
lk.new(colour, bs.inputs["Base Color"])
# Same lacquer as the letter down to the scallops; bare wood and lead stay satin.
def step(a, b):
    n = nd.new("ShaderNodeMapRange"); lk.new(paint, n.inputs[0]); n.inputs[3].default_value = a; n.inputs[4].default_value = b
    return n.outputs[0]


lk.new(step(.42, L["rough"]), bs.inputs["Roughness"])
# The point faces away from the main light: a little of its own colour keeps it vivid.
lk.new(colour, bs.inputs["Emission Color"]); lk.new(step(.20, 0), bs.inputs["Emission Strength"])
lk.new(step(0, .6), bs.inputs["Coat Weight"]); bs.inputs["Coat Roughness"].default_value = .08
body.data.materials.clear(); body.data.materials.append(pm)

# --- wall, lights, camera ---
bpy.ops.mesh.primitive_plane_add(size=60, location=(0, R + .30, 0), rotation=(math.pi / 2, 0, 0))
wall = bpy.context.object
wall.data.materials.append(mat("wall", L["wall"], .75))

centre = Vector((0, 0, (H + .5 + R + TIP) / 2))


def area(loc, size, power, color=(1, 1, 1)):
    d = bpy.data.lights.new("a", "AREA"); d.size = size; d.energy = power; d.color = color
    o = bpy.data.objects.new("a", d); o.location = loc; sc.collection.objects.link(o)
    o.rotation_euler = (centre - o.location).to_track_quat("-Z", "Y").to_euler()


area((-6.5, -9.0, 9.5), 4.2, 1050)
area((7.5, -6.5, 1.0), 4.0, 200, (.86, .90, 1))
w = bpy.data.worlds.new("w"); sc.world = w; w.use_nodes = True
w.node_tree.nodes["Background"].inputs[0].default_value = (1, 1, 1, 1)
w.node_tree.nodes["Background"].inputs[1].default_value = .40

cam = bpy.data.objects.new("c", bpy.data.cameras.new("c")); sc.collection.objects.link(cam); sc.camera = cam
up, side = (math.radians(a) for a in L["tilt"])
dist = 13.5
cam.location = centre + Vector((-math.sin(side) * math.cos(up), -math.cos(side) * math.cos(up), math.sin(up))) * dist
cam.rotation_euler = (centre - cam.location).to_track_quat("-Z", "Y").to_euler()
cam.data.lens = 36 * dist / (3.8 * 1.5)     # the mark fills about 63 % of the visible tile

sc.render.engine = "CYCLES"
sc.cycles.samples = SAMPLES; sc.cycles.use_denoising = True
try:
    pr = bpy.context.preferences.addons["cycles"].preferences
    for kind in ("OPTIX", "CUDA"):
        try: pr.compute_device_type = kind
        except TypeError: continue
        pr.get_devices()
        for d in pr.devices: d.use = d.type == kind
        if any(d.use for d in pr.devices): sc.cycles.device = "GPU"; break
except Exception as e: print("GPU off:", e)
print("DEVICE", sc.cycles.device)
sc.render.resolution_x = sc.render.resolution_y = SIZE
sc.view_settings.view_transform = "Standard"; sc.view_settings.exposure = .22
sc.render.film_transparent = True; sc.render.image_settings.color_mode = "RGBA"


def shot(name):
    sc.render.filepath = f"{OUT}/{name}.png"; bpy.ops.render.render(write_still=True)


# Hidden from the camera only: light still bounces, so the layers add up to the real picture.
wall.visible_camera = False; shot("letter")
wall.visible_camera = True; body.visible_camera = False; shot("shade")
body.hide_render = True; shot("wall")
