# Starred sequence unpacking: the starred target always receives a fresh list.
first, *rest = (1, 2, 3)
print(first, rest)

*head, tail = (1, 2, 3)
print(head, tail)

start, *middle, end = (1, 2, 3, 4, 5)
print(start, middle, end)

# an empty starred result
only, *empty = [7]
print(only, empty)

*empty_head, single = (8,)
print(empty_head, single)

both, *none, last = [9, 10]
print(both, none, last)

# list targets with a star
[a, *b] = [1, 2, 3, 4]
print(a, b)

[*c, d] = [5, 6, 7]
print(c, d)

# the starred result of a list is a new list, mutating it keeps the source unchanged
source = [1, 2, 3]
*copied, = source
copied.append(4)
print(source, copied)

# starred unpacking of strings and ranges
*letters, last_letter = "abc"
print(letters, last_letter)

begin, *others, final = range(5)
print(begin, others, final)

# a starred target inside a nested sequence
a, (*b,) = [1, [2, 3]]
print(a, b)

(c, *d), e = [7, 8, 9], 10
print(c, d, e)

# combined with for loops
for item, *variants in [[1, 2, 3], [4], [5, 6]]:
    print(item, variants)

# a starred target together with nested fixed targets
(x, y), *remaining = (1, 2), 3, 4, 5
print(x, y, remaining)

*remaining2, (z, zz) = 6, 7, (8, 9)
print(remaining2, z, zz)
