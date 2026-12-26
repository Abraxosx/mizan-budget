"""Prints screenshots into the build log as text, so a failed look can be checked without downloading artifacts."""
import base64
import io
import pathlib
import sys

from PIL import Image

root = pathlib.Path(sys.argv[1])
for path in sorted(root.rglob("*.png")):
    try:
        image = Image.open(path).convert("RGB")
    except OSError:  # a protected screen, such as the lock, gives an empty picture
        print("no picture:", path.name)
        continue
    image.thumbnail((420, 1400))
    out = io.BytesIO()
    image.save(out, "WEBP", quality=70)
    data = base64.b64encode(out.getvalue()).decode()
    print(f"IMG-BEGIN {path.stem}")
    for i in range(0, len(data), 4000):
        print("IMG", data[i:i + 4000])
    print("IMG-END")
