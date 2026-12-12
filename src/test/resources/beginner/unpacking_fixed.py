# Fixed-size sequence unpacking: tuples, lists, nested sequences and other iterables.
first, second = 1, 2
print(first, second)

[a, b] = 3, 4
print(a, b)

(c, d) = (5, 6)
print(c, d)

single, = (7,)
print(single)

empty_tuple_target = ()
print("empty ok")

w, x, y, z = (1, 2, 3, 4)
print(w, x, y, z)

five_items = (1, 2, 3, 4, 5)
p, q, r, s, t = five_items
print(p, q, r, s, t)

long_list = [10, 20, 30, 40, 50, 60]
h, i, j, k, l, m = long_list
print(h, i, j, k, l, m)

# a nested sequence target
n, (o, pp) = 1, (2, 3)
print(n, o, pp)

[a, [b, c]] = [4, [5, 6]]
print(a, b, c)

deep, (level, (deepest,)) = 1, (2, (3,))
print(deep, level, deepest)

# subscript targets inside a sequence
values = [0, 0, 0]
values[0], values[2] = 9, 8
print(values)

# other iterables: strings, ranges and tuples from functions
letter, other_letter = "ab"
print(letter, other_letter)

start, middle, end = range(3)
print(start, middle, end)

number, remainder = divmod(17, 5)
print(number, remainder)

# the right-hand side is evaluated once per target
evaluation = [0]
def once():
    evaluation[0] += 1
    return (1, 2)

left, right = once()
[also_left, also_right] = once()
print(evaluation[0], left, right, also_left, also_right)

# chained assignments reuse the same value
u, v = shared = [30, 40]
print(u, v, shared)

both = w, x = (60, 70)
print(both, w, x)
