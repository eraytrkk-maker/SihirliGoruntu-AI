"""Install the original artwork and isolate its crown and wordmark for export."""

from pathlib import Path
import sys

from PIL import Image, ImageDraw

source, destination = map(Path, sys.argv[1:])
image = Image.open(source).convert("RGBA")
assets = destination / "app/src/main/assets"
drawables = destination / "app/src/main/res/drawable-nodpi"

launcher = image.copy()
launcher.thumbnail((512, 512), Image.Resampling.LANCZOS)
launcher.save(drawables / "revelyra_launcher.png")
progress = image.copy()
progress.thumbnail((600, 600), Image.Resampling.LANCZOS)
progress.save(assets / "revelyra_progress.png")

# Coordinates use a 550 x 550 reference of the original launcher art.
# Manually trace the crown openings and exclude the portrait and decorative rays.
paths = [
    [(223,289),(241,305),(247,300),(248,291),(262,302),(275,277),
     (288,301),(301,290),(308,303),(329,288),(319,307),(313,329),
     (238,331),(235,315)],
    [(77,334),(118,334),(132,342),(137,350),(135,362),(122,372),(157,402),
     (147,408),(128,401),(99,376),(100,395),(109,397),(75,399),(82,389),(83,344)],
    [(133,341),(184,342),(184,355),(174,348),(151,348),(151,365),(168,365),
     (171,360),(173,375),(165,372),(151,372),(151,392),(175,391),(184,382),
     (187,397),(135,398),(140,391),(140,349)],
    [(177,337),(201,337),(197,343),(212,375),(227,343),(223,338),(237,338),(231,343),(209,399),(183,348)],
    [(222,342),(278,342),(278,356),(270,349),(243,349),(243,366),(260,365),
     (263,360),(265,375),(258,372),(243,372),(243,391),(267,391),(275,380),
     (277,398),(222,398),(231,390),(231,351)],
    [(276,342),(309,342),(304,349),(298,351),(298,390),(314,390),(325,381),
     (326,398),(276,398),(286,391),(286,349)],
    [(317,342),(352,342),(349,349),(343,350),(356,367),(370,350),(364,346),
     (389,342),(381,350),(361,375),(362,392),(371,398),(338,398),(346,391),
     (346,375),(327,349)],
    [(375,342),(414,341),(431,346),(437,355),(432,365),(420,372),(452,401),
     (444,406),(428,401),(398,374),(398,389),(406,397),(374,398),(384,389),(384,351)],
    [(413,396),(421,389),(448,337),(451,337),(474,390),(481,398),(452,398),
     (460,392),(454,377),(434,377),(428,391),(436,398),(413,399)],
]
width, height = image.size
mask = Image.new("L", image.size)
draw = ImageDraw.Draw(mask)
for path in paths:
    draw.polygon([(round(x * width / 550), round(y * height / 550)) for x, y in path], fill=255)
bounds = mask.getbbox()
logo = image.crop(bounds)
mask = mask.crop(bounds)
for y in range(logo.height):
    for x in range(logo.width):
        r, g, b, alpha = logo.getpixel((x, y))
        # Remove skin and shadow tones while retaining the metallic highlights.
        gold = min(1, max(0, (g - b - 15) / 25), max(0, (g - 80) / 70),
                   max(0, (g / max(r, 1) - .53) / .16))
        white = min(1, max(0, (min(r, g, b) - 207) / 30))
        mask.putpixel((x, y), round(mask.getpixel((x, y)) * alpha / 255 * max(gold, white) * .88))
logo.putalpha(mask)
logo.save(drawables / "revelyra_watermark.png")
