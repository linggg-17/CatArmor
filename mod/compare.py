"""compare.py <screenshots folder> [<screenshots folder of a run -Pwithout>]

Shader left, mod right, difference below. Prints how many pixels differ clearly. With a second folder, also whether vanilla armor
looks the same with and without the mod."""
import sys
from pathlib import Path
from PIL import Image, ImageChops


def compare(name, a, b, sheet_file=None):
    a, b = (Image.open(p).convert("RGB") for p in (a, b))
    diff = ImageChops.difference(a, b).convert("L")
    changed = sum(diff.histogram()[24:])
    print(f"{name:10} {changed:7} px {100 * changed / (a.width * a.height):6.2f}%")
    if sheet_file:
        sheet = Image.new("RGB", (a.width * 2, a.height * 2))
        sheet.paste(a, (0, 0))
        sheet.paste(b, (a.width, 0))
        sheet.paste(diff.point(lambda v: min(255, v * 4)), (0, a.height))
        sheet.save(sheet_file)


folder = Path(sys.argv[1])
for pack in sorted(folder.glob("*-pack.png")):
    compare(pack.name[:-9], pack, pack.with_name(pack.name.replace("-pack", "-mod")), folder / pack.name.replace("-pack", "-compare"))
if len(sys.argv) > 2:
    compare("vanilla", folder / "vanilla.png", Path(sys.argv[2]) / "vanilla.png")
