# Sequence unpacking in for loops.
pairs = [(1, 2), (3, 4), (5, 6)]
for left, right in pairs:
    print(left, right)

for [a, b] in [[10, 20], [30, 40]]:
    print(a, b)

for x, (y, z) in [(1, (2, 3)), (4, (5, 6))]:
    print(x, y, z)

# starred targets in for loops
for first, *rest in [[1, 2, 3], [4], [5, 6, 7]]:
    print(first, rest)

for *head, tail in [(1, 2), (3, 4, 5)]:
    print(head, tail)

# unpacking a string item of two characters
for one, two in ["ab", "cd"]:
    print(one, two)

# iterating a range of tuples built by divmod
results = []
for quotient, remainder in [divmod(17, 5), divmod(23, 4)]:
    results.append(quotient + remainder)
print(results)

# a for/else around unpacking targets
total = 0
for value, weight in [(1, 2), (3, 4)]:
    total += value * weight
else:
    total += 100
print(total)

# break interacts normally with an unpacking loop
found = None
for key, item in [(1, "one"), (2, "two")]:
    if key == 2:
        found = item
        break
print(found)

# nested loops with unpacking
grid = []
for row, index in [(0, 0), (0, 1)]:
    for tag, value in [("cell", row * 10 + index)]:
        grid.append((row, index, tag, value))
print(grid)
