# The keys and items views of a dictionary compare like sets: two views are
# equal when they cover the same entries, whatever the insertion order was,
# while a values view only equals itself.
first = {"a": 1, "b": 2}
second = {"b": 2, "a": 1}
other = {"a": 9, "b": 2}

print(first.keys() == first.keys())
print(first.keys() != first.keys())
print(first.keys() == second.keys())
print(first.items() == second.items())
print(first.keys() == other.keys())
print(first.items() == other.items())

# A values view is not set-like: it only equals itself.
values = first.values()
print(values == values)
print(first.values() == second.values())
print(first.values() == first.keys())

# Keys and items never mix, not even when they come from the same dictionary.
print(first.keys() == first.items())
print(first.items() == first.keys())

# Two empty views of set-like kinds are equal.
print({}.keys() == {}.items())
print({}.keys() == {}.values())

# Views do not equal values of other types.
print(first.keys() == "a", first.keys() == 42)

# The views stay live for equality too: a change is seen immediately.
third = {"x": 1}
left = third.keys()
right = {"x": 1}.keys()
print(left == right)
third["y"] = 2
print(left == right)
