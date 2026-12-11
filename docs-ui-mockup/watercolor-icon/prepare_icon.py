"""Adapt the supplied watercolor to launcher masks without regenerating the artwork."""
from pathlib import Path
import math
import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
RES = ROOT / 'app/src/main/res'
PAPER = (255, 248, 236)
SOURCE = Image.open(HERE / 'source-watercolor.jpg').convert('RGB')
# Keep the flower and its watercolor edges; fade the long stem below the head.
a = np.asarray(SOURCE).astype(np.float32)
y, x = np.mgrid[:a.shape[0], :a.shape[1]]

def smoothstep(lo, hi, v):
    t = np.clip((v - lo) / (hi - lo), 0, 1)
    return t*t*(3-2*t)

# Use broad feathering on the existing paper, not a hard cut through translucent paint.
r = np.sqrt(((x - 510) / 450)**2 + ((y - 449) / 405)**2)
alpha = (1 - smoothstep(.90, 1.14, r)) * (1 - smoothstep(768, 835, y))
# Remove isolated paint flecks below the head, while retaining a short stem.
stem_window = 1 - smoothstep(65, 125, np.abs(x - (612 + (y-590)*.15)))
alpha *= 1 - smoothstep(780, 820, y) * (1 - stem_window)
art = ImageEnhance.Color(SOURCE).enhance(1.10)
art = ImageEnhance.Contrast(art).enhance(1.035)
art = art.filter(ImageFilter.UnsharpMask(radius=1.1, percent=32, threshold=3))
art = art.convert('RGBA')
art.putalpha(Image.fromarray(np.uint8(np.clip(alpha, 0, 1) * 255)))
# Crop to the head; the fade keeps the paper edge invisible when composed on cream.
art = art.crop((55, 30, 965, 880)).resize((1024, 956), Image.Resampling.LANCZOS)
visible = Image.new('RGBA', (1024, 1024))
visible.alpha_composite(art, (0, 6))
flat = Image.new('RGBA', (1024, 1024), PAPER + (255,))
flat.alpha_composite(visible)
flat.convert('RGB').save(HERE / 'aster-watercolor-1024.png', optimize=True)

# Adaptive layers are 108 dp: launchers expose the central 72 dp.
# Keep the same 1024 px composition in the central 72 dp of a 1536 px layer.
foreground = Image.new('RGBA', (1536, 1536))
foreground.alpha_composite(visible, (256, 256))
foreground.save(RES / 'drawable-nodpi/ic_launcher_watercolor.png', optimize=True)
for density, size in [('mdpi',48), ('hdpi',72), ('xhdpi',96), ('xxhdpi',144), ('xxxhdpi',192)]:
    icon = flat.resize((size,size),Image.Resampling.LANCZOS)
    rounded_mask = Image.new('L',(size*4,size*4))
    ImageDraw.Draw(rounded_mask).rounded_rectangle((0,0,size*4-1,size*4-1), radius=size*4*.26, fill=255)
    icon.putalpha(rounded_mask.resize((size,size),Image.Resampling.LANCZOS))
    icon.save(RES / f'mipmap-{density}/ic_launcher.png', optimize=True)
    mask = Image.new('L',(size*4,size*4))
    ImageDraw.Draw(mask).ellipse((0,0,size*4-1,size*4-1),fill=255)
    icon.putalpha(mask.resize((size,size),Image.Resampling.LANCZOS))
    icon.save(RES / f'mipmap-{density}/ic_launcher_round.png', optimize=True)

# A silhouette for Android's optional themed icons, independent of the watercolor.
cx,cy = 53,51
angles = [-112,-77,-43,-9,26,63,102,140,178,213]
lengths = [29,32,31,33,29,26,30,32,30,28]
def petal(angle, length):
    t = math.radians(angle)
    u = np.array([math.cos(t),math.sin(t)])
    v = np.array([-u[1],u[0]])
    def p(r,w):
        return np.array([cx,cy])+u*r+v*w
    fmt = lambda q: ','.join(f'{n:.3f}' for n in q)
    return 'M'+fmt(p(10,-2))+' C'+fmt(p(length*.7,-6.4))+' '+fmt(p(length,-6.0))+' '+fmt(p(length,0))+' C'+fmt(p(length,6.0))+' '+fmt(p(length*.7,6.4))+' '+fmt(p(10,2))+' Z'
paths = [petal(angle,length) for angle,length in zip(angles,lengths)]
paths.append('M53,44 a7,7 0,1 0,0 14 a7,7 0,1 0,0 -14 Z')
paths.append('M57,63 C61,68 65,74 65,82 C65,84 62,84 62,82 C62,75 60,70 55,65 Z')
xml = '<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
xml += ''.join(f'    <path android:fillColor="#000000" android:pathData="{d}" />\n' for d in paths)
xml += '</vector>\n'
(RES / 'drawable/ic_launcher_monochrome.xml').write_text(xml)
mono_svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72"><rect width="108" height="108" fill="#E0E6F2"/><g fill="#35467A">'+''.join(f'<path d="{d}"/>' for d in paths)+'</g></svg>'
(HERE / 'aster-monochrome.svg').write_text(mono_svg)
print('Watercolor artwork, adaptive foreground, monochrome layer, and density icons generated.')
