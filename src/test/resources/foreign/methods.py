class Methods:
    """A receiver exposing one method per call shape.

    Every method returns a cheap raw int (or bool) on purpose: the benchmark measures
    the cost of the call round trip itself, not the conversion of the result, so the
    argument shapes are the only variable between the benchmarks.
    """

    def no_arg(self):
        return 7

    def one_long(self, v):
        return v + 1

    def one_double(self, v):
        return v + 0.5

    def one_str(self, s):
        return s + "!"

    def one_foreign(self, other):
        # `other` arrives as the original Python object (no copy); the result stays a
        # cheap int so only the argument-side conversion is measured
        return 5

    def three_long(self, a, b, c):
        return a + b + c

    def eight_long(self, a, b, c, d, e, f, g, h):
        return a + b + c + d + e + f + g + h

    def two_long_one_kw(self, a, b, c=0):
        return a + b + c

    def is_even(self, v):
        return v % 2 == 0
