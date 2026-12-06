# Test module used by the Milestone 0 JEP probe and the Orvet foreign-object tests.

VERSION = "1.0"
ANSWER = 42
BIG = 123456789012345678901234567890
PI = 3.14
NAME = "mymodule"
FLAG = True

SOME_LIST = [1, 2, 3]
SOME_DICT = {"a": 1, "b": 2}
SOME_TUPLE = (1, "two", 3.0)


def add(a, b):
    return a + b


def hello(name):
    return "Hello " + name


def values():
    return [1, 2, 3]


def divide(a, b):
    return a / b


def unknown_keyword(**kwargs):
    return kwargs


def no_args():
    return "no_args called"


class Counter:
    value = 42

    def __call__(self, x):
        return self.value + x

    def increment(self):
        self.value = self.value + 1
        return self.value


counter = Counter()


def __getattr__(name):
    # module-level __getattr__: exercised by the attribute-access tests
    if name == "magic":
        return "magic value"
    raise AttributeError("module 'mymodule' has no attribute '" + name + "'")


def echo(x):
    return x


def sum_list(items):
    return sum(items)


def keywords(a, b=10, *, separator=""):
    return str(a) + separator + str(b)


def make_pair(a, b):
    return (a, b)


def make_counter():
    return Counter()


def total(d):
    return sum(d.values())


def tuple_second(t):
    return t[1]
