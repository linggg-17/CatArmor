"""compare.py <screenshots folder>: shader left, mod right, difference below. Prints how many pixels differ clearly."""
import sys
from pathlib import Path
from PIL import Image, ImageChops

folder = Path(sys.argv[1])
for pack in sorted(folder.glob("*-pack.png")):
    a, b = (Image.open(p).convert("RGB") for p in (pack, pack.with_name(pack.name.replace("-pack", "-mod"))))
    diff = ImageChops.difference(a, b).convert("L")
    changed = sum(diff.histogram()[24:])
    print(f"{pack.name[:-9]:10} {changed:7} px {100 * changed / (a.width * a.height):6.2f}%")
    sheet = Image.new("RGB", (a.width * 2, a.height * 2))
    sheet.paste(a, (0, 0))
    sheet.paste(b, (a.width, 0))
    sheet.paste(diff.point(lambda v: min(255, v * 4)), (0, a.height))
    sheet.save(folder / pack.name.replace("-pack", "-compare"))
