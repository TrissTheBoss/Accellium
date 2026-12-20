#!/usr/bin/env python3
"""Compare the persisted block and biome sections of two isolated route worlds."""
import argparse
from collections import Counter
from io import BytesIO
import json
from pathlib import Path
import struct
import zlib


def read_exact(reader, size):
    if not 0 <= size <= 32 * 1024 * 1024:
        raise ValueError(f"Invalid NBT element size: {size}")
    data = reader.read(size)
    if len(data) != size:
        raise EOFError("Incomplete region or NBT data")
    return data


def number(reader, fmt):
    return struct.unpack(">" + fmt, read_exact(reader, struct.calcsize(fmt)))[0]


def string(reader):
    return read_exact(reader, number(reader, "H")).decode("utf-8", errors="surrogateescape")


def tag(reader, kind, depth=0):
    if depth > 64:
        raise ValueError("NBT nesting exceeds 64 levels")
    if kind in (1, 2, 3, 4, 5, 6):
        return number(reader, "bhiqfd"[kind - 1])
    if kind in (7, 11, 12):
        count = number(reader, "i")
        return read_exact(reader, count * {7: 1, 11: 4, 12: 8}[kind]).hex()
    if kind == 8:
        return string(reader)
    if kind == 9:
        item_type = number(reader, "B")
        size = number(reader, "i")
        if not 0 <= size <= 1_000_000:
            raise ValueError(f"Invalid NBT list length: {size}")
        return [tag(reader, item_type, depth + 1) for _ in range(size)]
    if kind == 10:
        values = {}
        while child := number(reader, "B"):
            name = string(reader)
            values[name] = tag(reader, child, depth + 1)
        return values
    raise ValueError(f"Unsupported NBT tag {kind}")


def palette_values(container, count, minimum_bits):
    if container is None:
        return None
    palette = [json.dumps(item[""] if isinstance(item, dict) and set(item) == {""} else item,
                          sort_keys=True, separators=(",", ":"), ensure_ascii=True)
               for item in container["palette"]]
    if len(palette) == 1:
        return [palette[0]] * count
    width = max(minimum_bits, (len(palette) - 1).bit_length())
    per_long = 64 // width
    data = bytes.fromhex(container["data"])
    longs = [word[0] for word in struct.iter_unpack(">Q", data)]
    if len(longs) != (count + per_long - 1) // per_long:
        raise ValueError(f"Incorrect packed palette length for {count} values")
    mask = (1 << width) - 1
    return [palette[longs[i // per_long] >> ((i % per_long) * width) & mask] for i in range(count)]


def compare_sections(reference, candidate):
    differences = Counter()
    for y in reference.keys() | candidate.keys():
        for key, count, minimum_bits in (("block_states", 4096, 4), ("biomes", 64, 1)):
            a = palette_values(reference.get(y, {}).get(key), count, minimum_bits)
            b = palette_values(candidate.get(y, {}).get(key), count, minimum_bits)
            if a == b:
                continue
            if a is None:
                a = ["<absent section>"] * count
            if b is None:
                b = ["<absent section>"] * count
            differences.update((key, original, changed) for original, changed in zip(a, b) if original != changed)
    return differences


def chunk(world, x, z):
    region = world / "dimensions" / "minecraft" / "overworld" / "region" / f"r.{x >> 5}.{z >> 5}.mca"
    with region.open("rb") as reader:
        reader.seek(4 * ((z & 31) * 32 + (x & 31)))
        location = number(reader, "I")
        offset, sectors = location >> 8, location & 255
        if offset < 2 or not sectors:
            raise ValueError(f"No persisted chunk at {x},{z} in {region}")
        reader.seek(offset * 4096)
        length = number(reader, "I")
        if not 1 < length <= sectors * 4096 - 4:
            raise ValueError(f"Invalid region record length {length} at {x},{z}")
        compression = number(reader, "B")
        encoded = read_exact(reader, length - 1)
    if compression in (1, 2):
        decoder = zlib.decompressobj(31 if compression == 1 else 15)
        limit = 32 * 1024 * 1024
        data = decoder.decompress(encoded, limit + 1)
        if len(data) > limit or not decoder.eof:
            raise ValueError(f"Truncated or oversized chunk at {x},{z}")
    elif compression == 3:
        data = encoded
    else:
        raise ValueError(f"Unsupported region compression {compression} at {x},{z}")
    reader = BytesIO(data)
    if number(reader, "B") != 10:
        raise ValueError(f"Unexpected NBT root at {x},{z}")
    string(reader)
    root = tag(reader, 10)
    if (root["xPos"], root["zPos"]) != (x, z):
        raise ValueError(f"Chunk coordinate mismatch at {x},{z}")
    if root["Status"] != "minecraft:full":
        raise ValueError(f"Chunk at {x},{z} did not reach full status: {root['Status']}")
    return {section["Y"]: section for section in root["sections"]}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--seconds", type=int, required=True, choices=range(30, 181),
                        metavar="30..180")
    parser.add_argument("--lanes", type=int, choices=(2, 4, 8), default=2)
    args = parser.parse_args()
    end_x = int(8192.5 + 6.4 * args.seconds) >> 4
    records = []
    differences = Counter()
    for z in range(512, 512 + 32 * args.lanes, 32):
        for x in range(512, end_x + 1):
            reference = chunk(args.reference, x, z)
            candidate = chunk(args.candidate, x, z)
            delta = compare_sections(reference, candidate)
            differences.update(delta)
            records.append({"x": x, "z": z, "changed_values": delta.total()})
    mismatches = sum(bool(record["changed_values"]) for record in records)
    changed_by_storage = Counter()
    for (storage, _, _), quantity in differences.items():
        changed_by_storage[storage] += quantity
    print(json.dumps({"mismatches": mismatches, "changed_values_by_storage": changed_by_storage,
                      "most_frequent_differences": differences.most_common(24),
                      "chunks": records}, indent=2))
    raise SystemExit(1 if mismatches else 0)


if __name__ == "__main__":
    main()
