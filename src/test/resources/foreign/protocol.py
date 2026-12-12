# Python fixture used by ForeignIntrinsicsTest: classes implementing the protocols
# that Orvet delegates to CPython on foreign objects.


class BoolResult:
    """A comparison result whose truthiness comes from __bool__."""

    def __init__(self, truthy):
        self.truthy = truthy

    def __bool__(self):
        return self.truthy


class IntBox:
    """A foreign object whose arithmetic returns raw Python integers, for the
    primitive-result benchmark scenario."""

    def __init__(self, value=0):
        self.value = value

    def _coerce(self, other):
        if isinstance(other, IntBox):
            return other.value
        if isinstance(other, int) and not isinstance(other, bool):
            return other
        return None

    def __add__(self, other):
        v = self._coerce(other)
        return self.value + v if v is not None else NotImplemented

    def __radd__(self, other):
        v = self._coerce(other)
        return v + self.value if v is not None else NotImplemented


class LenResult:
    """A comparison result whose truthiness comes from __len__."""

    def __init__(self, length):
        self.length = length

    def __len__(self):
        return self.length


class Probe:
    """Implements most of the Python protocols, delegating the decisions to its value."""

    def __init__(self, value=0, seq=None):
        self.value = value
        self.store = {}
        self.seq = list(seq) if seq is not None else []

    # -- numeric conversions

    def __int__(self):
        return self.value

    def __float__(self):
        return float(self.value)

    def __index__(self):
        return self.value

    # -- boolean and length

    def __bool__(self):
        return self.value != 0

    def __len__(self):
        if self.value < 0:
            raise TypeError("negative len")
        return self.value

    # -- arithmetic, reflected and in-place

    def _coerce(self, other):
        if isinstance(other, Probe):
            return other.value
        if isinstance(other, int) and not isinstance(other, bool):
            return other
        return None

    def __add__(self, other):
        v = self._coerce(other)
        return Probe(self.value + v) if v is not None else NotImplemented

    def __radd__(self, other):
        v = self._coerce(other)
        return Probe(v + self.value) if v is not None else NotImplemented

    def __iadd__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value + v
        return self

    def __sub__(self, other):
        v = self._coerce(other)
        return Probe(self.value - v) if v is not None else NotImplemented

    def __rsub__(self, other):
        v = self._coerce(other)
        return Probe(v - self.value) if v is not None else NotImplemented

    def __isub__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value - v
        return self

    def __mul__(self, other):
        v = self._coerce(other)
        return Probe(self.value * v) if v is not None else NotImplemented

    def __rmul__(self, other):
        v = self._coerce(other)
        return Probe(v * self.value) if v is not None else NotImplemented

    def __imul__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value * v
        return self

    def __truediv__(self, other):
        v = self._coerce(other)
        if v is None:
            return NotImplemented
        if v == 0:
            raise ZeroDivisionError("division by zero")
        return Probe(self.value / v)

    def __rtruediv__(self, other):
        v = self._coerce(other)
        if v is None:
            return NotImplemented
        if self.value == 0:
            raise ZeroDivisionError("division by zero")
        return Probe(v / self.value)

    def __itruediv__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value / v
        return self

    def __floordiv__(self, other):
        v = self._coerce(other)
        if v is None:
            return NotImplemented
        if v == 0:
            raise ZeroDivisionError("integer division or modulo by zero")
        return Probe(self.value // v)

    def __rfloordiv__(self, other):
        v = self._coerce(other)
        if v is None:
            return NotImplemented
        if self.value == 0:
            raise ZeroDivisionError("integer division or modulo by zero")
        return Probe(v // self.value)

    def __ifloordiv__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value // v
        return self

    def __mod__(self, other):
        v = self._coerce(other)
        if v is None:
            return NotImplemented
        if v == 0:
            raise ZeroDivisionError("integer modulo by zero")
        return Probe(self.value % v)

    def __rmod__(self, other):
        v = self._coerce(other)
        if v is None:
            return NotImplemented
        if self.value == 0:
            raise ZeroDivisionError("integer modulo by zero")
        return Probe(v % self.value)

    def __imod__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value % v
        return self

    def __pow__(self, other):
        v = self._coerce(other)
        return Probe(self.value ** v) if v is not None else NotImplemented

    def __rpow__(self, other):
        v = self._coerce(other)
        return Probe(v ** self.value) if v is not None else NotImplemented

    def __ipow__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value ** v
        return self

    def __lshift__(self, other):
        v = self._coerce(other)
        return Probe(self.value << v) if v is not None else NotImplemented

    def __rlshift__(self, other):
        v = self._coerce(other)
        return Probe(v << self.value) if v is not None else NotImplemented

    def __ilshift__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value << v
        return self

    def __rshift__(self, other):
        v = self._coerce(other)
        return Probe(self.value >> v) if v is not None else NotImplemented

    def __rrshift__(self, other):
        v = self._coerce(other)
        return Probe(v >> self.value) if v is not None else NotImplemented

    def __irshift__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value >> v
        return self

    def __and__(self, other):
        v = self._coerce(other)
        return Probe(self.value & v) if v is not None else NotImplemented

    def __rand__(self, other):
        v = self._coerce(other)
        return Probe(v & self.value) if v is not None else NotImplemented

    def __iand__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value & v
        return self

    def __or__(self, other):
        v = self._coerce(other)
        return Probe(self.value | v) if v is not None else NotImplemented

    def __ror__(self, other):
        v = self._coerce(other)
        return Probe(v | self.value) if v is not None else NotImplemented

    def __ior__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value | v
        return self

    def __xor__(self, other):
        v = self._coerce(other)
        return Probe(self.value ^ v) if v is not None else NotImplemented

    def __rxor__(self, other):
        v = self._coerce(other)
        return Probe(v ^ self.value) if v is not None else NotImplemented

    def __ixor__(self, other):
        v = self._coerce(other)
        if v is not None:
            self.value = self.value ^ v
        return self

    def __neg__(self):
        return Probe(-self.value)

    def __pos__(self):
        return Probe(+self.value)

    def __invert__(self):
        return Probe(~self.value)

    # -- equality and ordering (__ne__ is implemented independently of __eq__)

    def __eq__(self, other):
        v = self._coerce(other)
        return self.value == v if v is not None else NotImplemented

    def __ne__(self, other):
        v = self._coerce(other)
        return self.value != v if v is not None else NotImplemented

    def __lt__(self, other):
        v = self._coerce(other)
        return self.value < v if v is not None else NotImplemented

    def __le__(self, other):
        v = self._coerce(other)
        return self.value <= v if v is not None else NotImplemented

    def __gt__(self, other):
        v = self._coerce(other)
        return self.value > v if v is not None else NotImplemented

    def __ge__(self, other):
        v = self._coerce(other)
        return self.value >= v if v is not None else NotImplemented

    # -- hashing and items

    def __hash__(self):
        return hash(self.value)

    def __getitem__(self, key):
        return self.store[key]

    def __setitem__(self, key, value):
        self.store[key] = value

    def __delitem__(self, key):
        del self.store[key]

    def __contains__(self, item):
        return item in self.store

    # -- iteration

    def __iter__(self):
        return iter(self.seq)

    # -- representation

    def __str__(self):
        return "Probe(" + str(self.value) + ")"

    def __repr__(self):
        return "<Probe value=" + repr(self.value) + ">"

    def __format__(self, spec):
        if spec == "custom":
            return "PROBE!"
        if spec == "":
            return str(self)
        return format(self.value, spec)


class WeirdEq:
    """Rich comparisons returning non-boolean objects; __ne__ is implemented
    independently of __eq__."""

    def __init__(self, value):
        self.value = value

    def __eq__(self, other):
        if isinstance(other, WeirdEq):
            return BoolResult(self.value == other.value)
        return NotImplemented

    def __ne__(self, other):
        # deliberately NOT derived from __eq__
        if isinstance(other, WeirdEq):
            return BoolResult(self.value != other.value)
        return NotImplemented

    def __lt__(self, other):
        # truthiness decided by __len__ of the result
        if isinstance(other, WeirdEq):
            return LenResult(1 if self.value < other.value else 0)
        return NotImplemented

    def __gt__(self, other):
        # truthiness decided by __bool__ of the result
        if isinstance(other, WeirdEq):
            return BoolResult(self.value > other.value)
        return NotImplemented

    def __hash__(self):
        return hash(self.value)


class Unhashable:
    """An object whose type sets __hash__ to None."""

    __hash__ = None


class DivergentEq:
    """__eq__ and __ne__ are implemented independently: both claim True."""

    def __eq__(self, other):
        if isinstance(other, DivergentEq):
            return BoolResult(True)
        return NotImplemented

    def __ne__(self, other):
        if isinstance(other, DivergentEq):
            return BoolResult(True)
        return NotImplemented


class EqRaises:
    """__eq__ raises a TypeError when compared with any object; used to check that a
    TypeError raised by CPython itself still propagates (it is not an unconvertible
    value error)."""

    def __eq__(self, other):
        raise TypeError("comparison is not implemented")

    __hash__ = None


class NoIadd:
    """No __iadd__: the in-place add falls back to __add__."""

    def __init__(self, value=0):
        self.value = value

    def __add__(self, other):
        v = self._coerce(other)
        return NoIadd(self.value + v) if v is not None else NotImplemented

    def __radd__(self, other):
        v = self._coerce(other)
        return NoIadd(v + self.value) if v is not None else NotImplemented

    def _coerce(self, other):
        if isinstance(other, (NoIadd, Probe)):
            return other.value
        if isinstance(other, int) and not isinstance(other, bool):
            return other
        return None


# the same underlying Python object exposed through two different foreign wrappers
shared_a = ["shared"]
shared_b = shared_a

pair_of_shared = (shared_a, shared_b)

# a native list sliced through a foreign object in the conversion tests
shared_list = [10, 20, 30, 40]


def same_identity(*args, **kwargs):
    """True when every positional argument and every keyword value is the same object."""
    first = args[0]
    for arg in args:
        if arg is not first:
            return False
    for value in kwargs.values():
        if value is not first:
            return False
    return True


def same_elements(pair):
    """True when the two elements of the pair are the same object."""
    return pair[0] is pair[1]


def identity(value):
    """Returns its argument unchanged, for the conversion round-trip tests."""
    return value


def echo2(first, second):
    """Returns its first argument unchanged, for the two-argument invocation tests."""
    return first


def none_iterator():
    """An iterator that yields Python None twice and then stops."""
    yield None
    yield None


previous = None


def remember(value):
    """True when `value` is the same converted object as the one of the previous call;
    used to check that each invocation converts its arguments independently."""
    global previous
    same = previous is value
    previous = value
    return same


class PermissiveComparison:
    """Rich comparisons that accept operands of any type."""

    def __eq__(self, other):
        return BoolResult(True)

    def __ne__(self, other):
        return BoolResult(False)


class AsymmetricEq:
    """The result of equality depends on which object is the left operand."""

    def __init__(self, result):
        self.result = result

    def __eq__(self, other):
        if isinstance(other, AsymmetricEq):
            return self.result
        return NotImplemented


class Index:
    """An object accepted as an integer index through __index__."""

    def __init__(self, value):
        self.value = value

    def __index__(self):
        return self.value


class SliceSequence:
    """A foreign sequence that delegates scalar and slice indexing to a list."""

    def __init__(self, values):
        self.values = values

    def __getitem__(self, key):
        return self.values[key]


class StringSubclass(str):
    pass


class ReprWithStringSubclass:
    def __repr__(self):
        return StringSubclass("<repr from str subclass>")


# These objects cannot be represented as native Orvet values and deliberately
# remain PyForeignObjects when they cross the CPython/Orvet boundary.
opaque_range = range(0, 10, 2)
equivalent_range = range(0, 9, 2)
different_range = range(0, 10, 3)


def opaque_function():
    return 1


opaque_function_alias = opaque_function


def other_opaque_function():
    return 1


class OpaqueType:
    pass


OpaqueTypeAlias = OpaqueType


class OtherOpaqueType:
    pass


opaque_values = [opaque_range, opaque_function, OpaqueType]


class NativeKindsContainer:
    """Membership distinguishes the native value kinds passed from Orvet."""

    def __contains__(self, value):
        if isinstance(value, range):
            return value == range(0, 3)
        if callable(value):
            return value.__name__ == "native_function"
        return value is int


class CountingGenerator:
    """A generator that records how many times it was advanced: every __next__
    increments `reads`, whatever the outcome of the unpacking."""

    def __init__(self, items):
        self.items = list(items)
        self.reads = 0

    def __iter__(self):
        return self

    def __next__(self):
        if self.reads >= len(self.items):
            raise StopIteration
        self.reads += 1
        return self.items[self.reads - 1]
