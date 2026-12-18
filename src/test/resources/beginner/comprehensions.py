# List, set and dictionary comprehensions over the same small dataset.
temps = [21, 15, 30, 8, 26, 12]

warmer = [t * 10 for t in temps if t > 20]
print(warmer)

labels = {t // 10 for t in temps}
print(sorted(labels))

by_ten = {t // 10: t for t in temps if t % 2 == 0}
print(by_ten[2], by_ten[3])

pairs = [(x, y) for x in range(3) for y in range(x)]
print(pairs)

# an assignment expression inside a comprehension binds in the containing scope
last = 0
seen = [(last := t) for t in temps]
print(last, len(seen))

# comprehension nesting and isolation of the iteration variables
nested = [[c for c in word] for word in ["ab", "cd"]]
print(nested)

x = 42
_ = [x for x in range(3)]
print(x)
