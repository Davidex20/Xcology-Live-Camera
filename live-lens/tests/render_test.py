"""Render the production GLSL in a 16 x 16 headless Mesa OpenGL ES 2 surface (Linux)."""
import ctypes as c
import os
from pathlib import Path

os.environ.setdefault("EGL_PLATFORM", "surfaceless")
egl = c.CDLL("libEGL.so.1")
gl = c.CDLL("libGLESv2.so.2")
I, U, F, P = c.c_int, c.c_uint, c.c_float, c.c_void_p
ip, up = c.POINTER(I), c.POINTER(U)


def bind(lib, name, ret, *args):
    f = getattr(lib, name)
    f.argtypes, f.restype = args, ret
    return f


def ints(*values):
    return (I * len(values))(*values)


def floats(*values):
    return (F * len(values))(*values)


def es(name, ret, *args):
    return bind(gl, name, ret, *args)


display = bind(egl, "eglGetDisplay", P, P)(None)
assert bind(egl, "eglInitialize", U, P, ip, ip)(display, None, None)
assert bind(egl, "eglBindAPI", U, U)(0x30A0)
config, count = P(), I()
attrs = ints(0x3033, 1, 0x3040, 4, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3038)
assert bind(egl, "eglChooseConfig", U, P, ip, c.POINTER(P), I, ip)(
    display, attrs, c.byref(config), 1, c.byref(count)) and count.value == 1
surface = bind(egl, "eglCreatePbufferSurface", P, P, P, ip)(display, config, ints(0x3057, 16, 0x3056, 16, 0x3038))
ctx = bind(egl, "eglCreateContext", P, P, P, P, ip)(display, config, None, ints(0x3098, 2, 0x3038))
assert bind(egl, "eglMakeCurrent", U, P, P, P, P)(display, surface, surface, ctx)

program = es("glCreateProgram", U)()
shaders = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
for stage, filename in [(0x8B31, "lens_vertex.glsl"), (0x8B30, "lens_fragment.glsl")]:
    sid = es("glCreateShader", U, U)(stage)
    source = c.c_char_p((shaders / filename).read_bytes())
    es("glShaderSource", None, U, I, c.POINTER(c.c_char_p), ip)(sid, 1, c.byref(source), None)
    es("glCompileShader", None, U)(sid)
    ok = I()
    es("glGetShaderiv", None, U, U, ip)(sid, 0x8B81, c.byref(ok))
    if not ok.value:
        log = c.create_string_buffer(2048)
        es("glGetShaderInfoLog", None, U, I, ip, P)(sid, len(log), None, log)
        raise AssertionError(log.value)
    es("glAttachShader", None, U, U)(program, sid)

es("glLinkProgram", None, U)(program)
es("glGetProgramiv", None, U, U, ip)(program, 0x8B82, c.byref(ok))
assert ok.value, "Shader program link failed"
es("glUseProgram", None, U)(program)
es("glViewport", None, I, I, I, I)(0, 0, 16, 16)
es("glEnable", None, U)(0x0BE2)
es("glBlendFunc", None, U, U)(0x0302, 0x0303)
quad = floats(0, 0, 0, 1, 1, 0, 1, 1)
edges = floats(1, 1, 1, 1)
for name, size, data in [("aPosition", 2, quad), ("aTexture", 2, quad), ("aEdge", 1, edges)]:
    loc = es("glGetAttribLocation", I, U, c.c_char_p)(program, name.encode())
    es("glEnableVertexAttribArray", None, U)(loc)
    es("glVertexAttribPointer", None, U, I, U, c.c_ubyte, I, P)(loc, size, 0x1406, 0, 0, data)


def loc(name):
    return es("glGetUniformLocation", I, U, c.c_char_p)(program, name.encode())


def scalar(name, value):
    es("glUniform1f", None, I, F)(loc(name), value)


texture = U()
es("glGenTextures", None, I, up)(1, c.byref(texture))
es("glBindTexture", None, U, U)(0x0DE1, texture.value)
for param in [0x2801, 0x2800]:
    es("glTexParameteri", None, U, U, I)(0x0DE1, param, 0x2600)
for param in [0x2802, 0x2803]:
    es("glTexParameteri", None, U, U, I)(0x0DE1, param, 0x812F)
pixels = (c.c_ubyte * 8)(220, 50, 20, 255, 20, 190, 40, 255)
es("glTexImage2D", None, U, I, I, I, I, I, U, U, P)(0x0DE1, 0, 0x1908, 2, 1, 0, 0x1908, 0x1401, pixels)
es("glUniform2f", None, I, F, F)(loc("uScale"), 1, 1)
es("glUniform2f", None, I, F, F)(loc("uTexel"), .5, 1)
scalar("uFeather", .1)
scalar("uDetail", 0)
scalar("uLightGain", 1)
scalar("uMirror", 1)


def sample(x, strength):
    scalar("uStrength", strength)
    es("glClearColor", None, F, F, F, F)(0, 0, 1, 1)
    es("glClear", None, U)(0x4000)
    es("glDrawArrays", None, U, I, I)(5, 0, 4)
    pixel = (c.c_ubyte * 4)()
    es("glReadPixels", None, I, I, I, I, U, U, P)(x, 8, 1, 1, 0x1908, 0x1401, pixel)
    assert not es("glGetError", U)()
    return tuple(pixel[:3])


def near(rgb, expected):
    assert all(abs(a-b) < 4 for a, b in zip(rgb, expected)), (rgb, expected)


near(sample(2, 0), (0, 0, 255))
near(sample(2, .5), (110, 25, 138))
near(sample(2, 1), (220, 50, 20))
scalar("uMirror", -1)
near(sample(2, 1), (20, 190, 40))
scalar("uLightGain", .7)
near(sample(2, 1), (14, 133, 28))
for i in range(4):
    edges[i] = .05
near(sample(2, 1), (7, 66, 141))
for i in range(4):
    edges[i] = 0
near(sample(2, 1), (0, 0, 255))
print("Production shaders compiled, linked and passed 7 pixel checks")

