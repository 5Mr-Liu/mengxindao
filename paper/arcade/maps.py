"""Bake NetherGames Java block exports into the arcade's chunk generator.

Pass a directory with <id>.blocks (x y z java_block_state per line)
and the upstream MurderMystery.yml. Sources and attribution are in res/NOTICE.txt.
Run offline with Python 3.10+ and PyYAML. Never copy world NBT or entities.
"""
from pathlib import Path
import gzip, math, re, sys, yaml

src = Path(sys.argv[1])
out = Path(__file__).parent / "res"
murders = yaml.safe_load((src / "MurderMystery.yml").read_text())["arenas"]


def load(key, offset=0):
    blocks = {}
    for line in (src / (key + ".blocks")).read_text().splitlines():
        x, y, z, b = line.split()
        b = b.removeprefix("minecraft:")
        if b.startswith(("command_block", "structure_", "spawner", "nether_portal", "jigsaw", "lava", "fire[")):
            continue
        if "_leaves[" in b:
            b = b.replace("persistent=false", "persistent=true")
        blocks[int(x)-offset, int(y), int(z)-offset] = b
    return blocks


def bake(name):
    rows = (f"{x} {y} {z} {b}\n" for (x, y, z), b in sorted(d.items()))
    (out / (name+".gz")).write_bytes(gzip.compress("".join(rows).encode(), 9, mtime=0))
    print(name, len(d))


def disk(x,z,r):
    return ((i,j) for i in range(x-r,x+r+1) for j in range(z-r,z+r+1) if math.hypot(i-x,j-z)<=r+.25)


def rotation(x,z):
    return ((x,z),(-z,x),(-x,-z),(z,-x))


# Elevated tiled dance floor, with audio towers, animated lights and a clear fall zone.
d = load("DLS-Spaceport")
for x in range(-20,21):
    for z in range(-20,21):
        for y in range(61,80):
            d.pop((x,y,z),None)
        r = max(abs(x),abs(z))
        if r<=13:
            d[x,68,z] = ["cyan","purple","magenta","light_blue"][((x+13)//3+(z+13)//3)%4]+"_concrete"
        elif r in (17,18):
            d[x,66,z] = "sea_lantern" if (x+z)%4==0 else "black_concrete"
        elif r==19:
            d[x,67,z]="cyan_stained_glass"
for i in range(-15,16):
    height = 2+int((math.sin(i*1.7)+1)*3)
    for x,z in rotation(i,18):
        for h in range(height):
            d[x,68+h,z] = ("cyan" if h<4 else "magenta")+"_stained_glass"
        d[x,68+height,z]="sea_lantern"
for x,z in rotation(16,16):
    for h in range(11):
        for i,j in disk(x,z,1):
            d[i,68+h,j]="sea_lantern" if h in (0,5,10) else "black_concrete"
        if h in (2,3,7,8):
            d[x-(1 if x>0 else -1),68+h,z]="note_block"
            d[x,68+h,z-(1 if z>0 else -1)]="note_block"
bake("colors")

# Suspended lantern festival over the original koi garden.
d=load("DLS-Yinyang",128)
for i in range(8):
    t=i*math.pi/4
    x,z=round(math.cos(t)*13), round(math.sin(t)*13)
    color=["red","orange","yellow","lime","cyan","blue","purple","pink"][i]
    for h in range(53,79):
        d[x,h,z]="sea_lantern" if h%6==0 else "dark_prismarine"
        if h>59:
            for u,v in rotation(1,0):
                d[x+u,h,z+v]=color+("_stained_glass" if h%6==0 else "_concrete")
    for u,v in disk(x,z,1):
        d[u,79,v]=color+"_wool" if (u,v)!=(x,z) else "sea_lantern"
for i in range(24):
    t=i*math.pi/12
    x,z=round(math.cos(t)*35),round(math.sin(t)*35)
    y=78+(i*7)%15
    for h in range(-3,4):
        for a,b in disk(x,z,1 if abs(h)==3 else 2):
            d[a,y+h,b]="dark_oak_planks" if abs(h)==3 else "sea_lantern" if h==0 else ("red" if i%2 else "orange")+"_stained_glass"
    for h in range(4,8):
        d[x,y-h,z]="gold_block" if h==7 else "chain"
bake("pillars")

# Preserve the garden walls. Add four offset hurdles, two climbing loops and spring pads.
d=load("DLS-Garden")
for a,b in rotation(1,0):
    def put(x,h,z,s):
        d[x*a-z*b,60+h,z*a+x*b]=s
    for i in range(-8,9):
        height=min(4,9-abs(i))
        for j in range(-1,2):
            put(i,height-1,12+j,"spruce_planks" if j==0 else "dark_oak_planks")
            if abs(i) in (4,8) and j!=0:
                for h in range(height-1):
                    put(i,h,12+j,"stone_bricks")
                put(i,height-1,12+j,"sea_lantern")
    for x in range(-3,4):
        put(x,0,5,"mossy_stone_bricks")
        if abs(x)>1:
            put(x,1,5,"oak_leaves[persistent=true]")
    for x in range(-2,3):
        for z in range(16,21):
            put(x,-1,z,"slime_block" if abs(x)<2 and 16<z<20 else "yellow_concrete")
    for x,z in [(16,7),(15,8),(17,7),(16,9),(17,9),(18,10)]:
        for h in range(1+(x+z)%3):
            put(x,h,z,"hay_block")
bake("tag")

d=load("DLS-Oriental")
for x in range(-17,18):
    for z in range(-17,18):
        r=max(abs(x),abs(z))
        d[x,79,z]=("grass_block" if r<=15 else "dark_prismarine" if r==16 else "sea_lantern" if (x+z)%4==1 else "smooth_quartz")
        for y in range(80,106):
            d.pop((x,y,z),None)
for x,z in rotation(17,17):
    for h in range(8):
        d[x,80+h,z]="stripped_dark_oak_log"
    for i,j in disk(x,z,2):
        d[i,88,j]="prismarine_bricks"
    for i,j in disk(x,z,1):
        d[i,89,j]="dark_prismarine"
    d[x,90,z]="gold_block"
    for i,j in rotation(1,0):
        d[x+i,87,z+j]="sea_lantern"
bake("build")

for k,name in [("MM-Academy","academy"),("MM-Mall","mall")]:
    d=load(k)
    points=[]
    for p in murders[k]["resources"]["spawn"]:
        x,y,z=map(lambda a: math.floor(p[a]),"xyz")
        if (x,y-1,z) not in d or (x,y+1,z) in d:
            continue
        foot=d.get((x,y,z),"")
        if foot and "carpet" not in foot:
            continue
        def visible(yaw):
            rad=math.radians(yaw)
            for i in range(1,24):
                dx=round(-i*math.sin(rad))
                dz=round(i*math.cos(rad))
                if (x+dx,y+1,z+dz) in d or (x+dx,y,z+dz) in d and "carpet" not in d[x+dx,y,z+dz]:
                    return i
            return 24
        yaw=max(range(-180,180,15),key=visible)
        points.append(f"{x} {y} {z} {yaw}")
    assert len(points)>=12
    (out/(name+".txt")).write_text("\n".join(points)+"\n")
    bake(name)
