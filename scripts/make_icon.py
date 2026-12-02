"""Draws Resources/AppIcon.png (1024x1024) in the macOS Big Sur icon grid."""
import sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

S = 1024
out = sys.argv[1]
font_path = sys.argv[2]
img = Image.new("RGBA", (S, S), (0, 0, 0, 0))

# Shadow + squircle body (824px within 1024 canvas)
inset, r = 100, 185
shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
ImageDraw.Draw(shadow).rounded_rectangle((inset, inset + 14, S - inset, S - inset + 14), r, fill=(0, 0, 0, 110))
img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(18)))

grad = Image.new("RGBA", (S, S))
gd = ImageDraw.Draw(grad)
top, bot = (64, 156, 255), (10, 72, 214)
for y in range(S):
    t = y / S
    gd.line([(0, y), (S, y)], fill=tuple(int(top[i] + (bot[i] - top[i]) * t) for i in range(3)) + (255,))
mask = Image.new("L", (S, S), 0)
ImageDraw.Draw(mask).rounded_rectangle((inset, inset, S - inset, S - inset), r, fill=255)
img.paste(grad, (0, 0), mask)
ov = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(ov)

# Light edge on top
d.rounded_rectangle((inset, inset, S - inset, S - inset), r, outline=(255, 255, 255, 60), width=4)

# Zipper strip down the left third
zx = 330
d.rectangle((zx - 34, inset, zx + 34, S - inset), fill=(0, 20, 90, 70))
for i, y in enumerate(range(inset + 30, 600, 46)):
    x0 = zx - 30 if i % 2 == 0 else zx
    d.rounded_rectangle((x0, y, x0 + 30, y + 26), 6, fill=(255, 255, 255, 235))
# Zipper pull
d.rounded_rectangle((zx - 40, 600, zx + 40, 700), 18, fill=(255, 255, 255, 255))
d.rounded_rectangle((zx - 16, 640, zx + 16, 680), 8, fill=(10, 72, 214, 255))
clip = Image.new("RGBA", (S, S), (0, 0, 0, 0))
clip.paste(ov, (0, 0), mask)
img.alpha_composite(clip)
ov = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(ov)

# "7z" lettering
font = ImageFont.truetype(font_path, 330)
text = "7z"
bbox = d.textbbox((0, 0), text, font=font)
w, h = bbox[2] - bbox[0], bbox[3] - bbox[1]
tx, ty = 615 - w // 2 - bbox[0], 512 - h // 2 - bbox[1]
d.text((tx + 4, ty + 10), text, font=font, fill=(0, 30, 110, 90))
d.text((tx, ty), text, font=font, fill=(255, 255, 255, 255))
img.alpha_composite(ov)
img.save(out)
