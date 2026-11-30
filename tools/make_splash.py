"""Membuat video splash (tanpa teks; nama app ditampilkan dari strings.xml)."""
import math
import subprocess
import sys

from PIL import Image, ImageDraw

W, H, FPS, FRAMES, S = 540, 960, 30, 66, 2
BG, FG = (57, 73, 171), (255, 255, 255)
CX, CY = W * S // 2, H * S * 45 // 100


def clamp(x):
    return max(0.0, min(1.0, x))


def ease_out(x):
    return 1 - (1 - clamp(x)) ** 3


def ease_back(x):
    x = clamp(x) - 1
    return 1 + 2.7 * x ** 3 + 1.7 * x ** 2


def arrow(draw, dx, dy, direction):
    points = [(-90, -16), (30, -16), (30, -52), (96, 0), (30, 52), (30, 16), (-90, 16)]
    draw.polygon([(CX + dx + x * direction * S, CY + dy + y * S) for x, y in points], fill=BG)


def frame(i):
    t = i / FPS
    img = Image.new("RGB", (W * S, H * S), BG)
    d = ImageDraw.Draw(img)
    # Riak yang melebar dari tengah.
    for k in range(2):
        p = clamp((t - 0.55 - k * 0.3) / 0.9)
        if 0 < p < 1:
            r = (150 + 150 * ease_out(p)) * S
            mix = (1 - p) * 0.45
            color = tuple(round(b + (f - b) * mix) for b, f in zip(BG, FG))
            d.ellipse([CX - r, CY - r, CX + r, CY + r], outline=color, width=6 * S)
    r = 140 * ease_back(t / 0.6) * S
    if r > 1:
        d.ellipse([CX - r, CY - r, CX + r, CY + r], fill=FG)
    # Dua panah masuk dari arah berlawanan, hanya terlihat di dalam lingkaran.
    p = ease_out((t - 0.35) / 0.6)
    if p > 0 and r > 1:
        mask = Image.new("L", img.size, 0)
        layer = img.copy()
        ld = ImageDraw.Draw(layer)
        shift = (1 - p) * 260 * S
        arrow(ld, -shift, -62 * S, 1)
        arrow(ld, shift, 62 * S, -1)
        ImageDraw.Draw(mask).ellipse([CX - r, CY - r, CX + r, CY + r], fill=255)
        img.paste(layer, (0, 0), mask)
        d = ImageDraw.Draw(img)
    # Titik pemuatan.
    for k in range(3):
        a = clamp((t - 0.9) / 0.3)
        if a > 0:
            bounce = max(0.0, math.sin((t * 2.2 - k * 0.18) * 2 * math.pi))
            x = CX + (k - 1) * 44 * S
            y = CY + (230 - 18 * bounce) * S
            rr = 9 * a * S
            d.ellipse([x - rr, y - rr, x + rr, y + rr], fill=FG)
    return img.resize((W, H), Image.LANCZOS)


def main(out):
    cmd = [
        "ffmpeg", "-y", "-loglevel", "error",
        "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-vf", "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p",
        "-c:v", "libx264", "-profile:v", "baseline", "-level", "3.1", "-crf", "23",
        "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709",
        "-movflags", "+faststart", "-an", out,
    ]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    for i in range(FRAMES):
        proc.stdin.write(frame(i).tobytes())
    proc.stdin.close()
    if proc.wait() != 0:
        sys.exit("ffmpeg gagal")


if __name__ == "__main__":
    main(sys.argv[1])
