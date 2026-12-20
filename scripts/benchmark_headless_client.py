"""Minimal Minecraft 26.3 client for the loopback benchmark."""
from collections import Counter
import socket
import struct
import threading
import time
import uuid
import zlib


HOST = "127.0.0.1"
PROTOCOL = 777
MAX_PACKET = 8 * 1024 * 1024


def offline_uuid(name):
    from hashlib import md5
    return uuid.UUID(bytes=md5(f"OfflinePlayer:{name}".encode()).digest(), version=3)


def varint(value):
    encoded = bytearray()
    while value >= 128:
        encoded.append((value & 127) | 128)
        value >>= 7
    encoded.append(value)
    return bytes(encoded)


def read_varint(read):
    value = 0
    for shift in range(0, 35, 7):
        data = read(1)
        if not data:
            raise EOFError('Connection closed while reading a VarInt')
        byte = data[0]
        value |= (byte & 127) << shift
        if byte < 128:
            return value
    raise ValueError("Invalid VarInt")


def split_varint(data):
    from io import BytesIO
    stream = BytesIO(data)
    value = read_varint(stream.read)
    return value, stream.read()


def protocol_string(value):
    data = value.encode()
    return varint(len(data)) + data


class HeadlessClient:
    def __init__(self, port, name, chunks_per_tick, chunk_delay=0.0):
        self.socket = socket.create_connection((HOST, port), timeout=45)
        self.stream = self.socket.makefile("rb")
        self.chunk_delay = 0.0
        if chunk_delay:
            self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 65536)
        self.name = name
        self.chunks_per_tick = chunks_per_tick
        self.compressed = False
        self.stopping = False
        self.error = None
        self.counts = Counter()
        self.lock = threading.Lock()
        self.thread = threading.Thread(target=self.run, name=name)
        self.thread.start()

    def send(self, packet_id, payload=b""):
        body = varint(packet_id) + payload
        if self.compressed:
            body = b"\0" + body
        self.socket.sendall(varint(len(body)) + body)

    def receive(self):
        size = read_varint(self.stream.read)
        if not 0 < size <= MAX_PACKET:
            raise ValueError(f"Invalid frame length {size}")
        body = self.stream.read(size)
        if len(body) != size:
            raise EOFError("Server closed the connection")
        if self.compressed:
            expected, body = split_varint(body)
            if expected:
                if expected > MAX_PACKET:
                    raise ValueError("Compressed packet exceeds benchmark limit")
                decoder = zlib.decompressobj()
                body = decoder.decompress(body, expected + 1)
                if len(body) != expected or not decoder.eof or decoder.unused_data:
                    raise ValueError("Invalid compressed packet")
        packet, payload = split_varint(body)
        return packet, payload, size + len(varint(size))

    def run(self):
        try:
            self.send(0, varint(PROTOCOL) + protocol_string(HOST)
                      + struct.pack(">H", self.socket.getpeername()[1]) + b"\x02")
            self.send(0, protocol_string(self.name) + offline_uuid(self.name).bytes)
            self.login()
            self.configure()
            self.play()
        except (OSError, EOFError, IndexError, ValueError, zlib.error) as error:
            if not self.stopping:
                self.error = error

    def login(self):
        while True:
            packet, body, _ = self.receive()
            if packet == 2:
                self.send(3)
                return
            if packet == 3:
                self.compressed = True
            elif packet == 4:
                query, _ = split_varint(body)
                self.send(2, varint(query) + b"\0")
            else:
                raise ValueError(f"Unexpected login packet {packet}: {body[:160]!r}")

    def configure(self):
        self.send(0, protocol_string("en_us") + bytes((10, 0, 1, 127, 1, 0, 1, 0)))
        while True:
            packet, body, _ = self.receive()
            if packet == 3:
                self.send(3)
                return
            if packet in (4, 5):
                self.send(packet, body)
            elif packet == 15:
                self.send(7, b"\0")  # Receive all registry data.
            elif packet == 2:
                raise ValueError(f"Configuration disconnect: {body[:160]!r}")

    def play(self):
        position = (0.0,) * 5
        loaded = False
        while True:
            packet, body, wire_size = self.receive()
            with self.lock:
                self.counts[packet] += 1
                self.counts["wire_bytes"] += wire_size
                if packet == 46:
                    self.counts["chunk_wire_bytes"] += wire_size
            if packet == 46 and self.chunk_delay:
                time.sleep(self.chunk_delay)
            if packet == 11:
                self.send(11, struct.pack(">f", self.chunks_per_tick))
                if not loaded:
                    self.send(44)
                    loaded = True
            elif packet == 45:
                self.send(28, body)
            elif packet == 62:
                self.send(45, body)
            elif packet == 73:
                teleport, update = split_varint(body)
                x, y, z, _, _, _, yaw, pitch, relatives = struct.unpack(">ddddddffi", update)
                position = tuple(value + old if relatives & (1 << index) else value
                                 for index, (value, old) in enumerate(zip((x, y, z, yaw, pitch), position)))
                self.send(0, varint(teleport) + struct.pack(">dddff", *position))
            elif packet == 84:
                loaded = False
            elif packet == 32:
                raise ValueError(f"Play disconnect: {body[:160]!r}")

    def snapshot(self):
        if self.error is not None:
            raise RuntimeError(f"{self.name}: {self.error}") from self.error
        with self.lock:
            return {name: self.counts[packet] for name, packet in (
                ("chunk", 46), ("batch", 11), ("entity_add", 1),
                ("entity_remove", 78), ("chunk_forget", 38),
                ("wire_bytes", "wire_bytes"), ("chunk_wire_bytes", "chunk_wire_bytes"),
            )}

    def close(self):
        self.stopping = True
        try:
            self.socket.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        self.thread.join()
        self.stream.close()
        self.socket.close()
