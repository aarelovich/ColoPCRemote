#!/usr/bin/env python3
"""Pretend to be the phone: discover the PC, then wiggle the mouse and type."""
import socket, time

u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
u.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
u.settimeout(2)
u.sendto(b"COLOPC_DISCOVER", ("255.255.255.255", 5051))
reply, (host, _) = u.recvfrom(1024)
port = int(reply.split()[1])
print(f"Found server at {host}:{port}")

s = socket.create_connection((host, port))
for _ in range(4):
    for dx, dy in [(10, 0), (0, 10), (-10, 0), (0, -10)]:
        for _ in range(10):
            s.sendall(f"M {dx} {dy}\n".encode())
            time.sleep(0.01)
s.sendall(b"P\n")
print("Mouse wiggled. Typing in 3 seconds - focus a text field!")
time.sleep(3)
s.sendall(b"T Hello from ColoPCRemote!\n")
s.close()
