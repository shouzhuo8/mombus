"""Draws the launcher icons Android 7.x needs as bitmaps (newer versions use the vector in mipmap-anydpi-v26).

The picture is the same yellow bus as res/drawable/ic_launcher_foreground.xml on a blue disc.
Standard library only.

    python make_icons.py            from the project folder
"""
import os
import struct
import zlib

BLUE = (21, 101, 192)
YELLOW = (255, 193, 7)
DARK = (18, 37, 58)
PALE = (255, 246, 208)


def rounded_rect(u, v, x0, y0, x1, y1, r):
    if not (x0 <= u <= x1 and y0 <= v <= y1):
        return False
    cx = x0 + r if u < x0 + r else x1 - r if u > x1 - r else None
    cy = y0 + r if v < y0 + r else y1 - r if v > y1 - r else None
    return cx is None or cy is None or (u - cx) ** 2 + (v - cy) ** 2 <= r * r


def disc(u, v, cx, cy, r):
    return (u - cx) ** 2 + (v - cy) ** 2 <= r * r


def bus_colour(u, v):
    """Colour of the bus picture at a point of its 108 x 108 sheet, or None."""
    if rounded_rect(u, v, 30, 29, 78, 74, 7):
        if rounded_rect(u, v, 37, 37, 52, 50, 0) or rounded_rect(u, v, 56, 37, 71, 50, 0):
            return DARK
        if rounded_rect(u, v, 36, 55, 42, 59, 2) or rounded_rect(u, v, 66, 55, 72, 59, 2):
            return PALE
        return YELLOW
    if disc(u, v, 43, 74, 6) or disc(u, v, 65, 74, 6):
        return DARK
    return None


def pixel(x, y, size):
    """Average over a 3 x 3 of samples for smooth edges."""
    total = [0, 0, 0, 0]
    for dx in (0.17, 0.5, 0.83):
        for dy in (0.17, 0.5, 0.83):
            u, v = (x + dx) * 108.0 / size, (y + dy) * 108.0 / size
            if not disc(u, v, 54, 54, 54):
                continue
            colour = bus_colour((u - 54) / 0.78 + 54, (v - 54) / 0.78 + 54) or BLUE
            for i in range(3):
                total[i] += colour[i]
            total[3] += 255
    if total[3] == 0:
        return (0, 0, 0, 0)
    return tuple(total[i] // 9 for i in range(4))


def write_png(path, size):
    rows = bytearray()
    for y in range(size):
        rows.append(0)
        for x in range(size):
            rows += bytes(pixel(x, y, size))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    with open(path, "wb") as handle:
        handle.write(b"\x89PNG\r\n\x1a\n")
        handle.write(chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)))
        handle.write(chunk(b"IDAT", zlib.compress(bytes(rows), 9)))
        handle.write(chunk(b"IEND", b""))


if __name__ == "__main__":
    res = os.path.join("app", "src", "main", "res")
    for folder, size in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        target = os.path.join(res, "mipmap-" + folder, "ic_launcher.png")
        write_png(target, size)
        print(target, size)
