# Set displays: deduplication, equality and fresh-set semantics.
# Outputs stay order-independent: sets are only compared, never printed.
singles = {40, 2}
duplicates = {40, 40, 2, 2, 2}

print(singles == duplicates)
print(singles == {2, 40})
print(singles == {41, 2})

# 1, 1.0 and True are equal and hash equal, they collapse into one element
print({1, 1.0, True} == {1})

# element expressions are evaluated and their values collected
x = 1
mixed = {x + 1, x * 10}
print(mixed == {2, 10})

# a display builds a fresh set on every evaluation
def pair(value):
    return {value, value + 1}

first = pair(7)
second = pair(7)
print(first == second)
print(first is second)

# braces with a colon are dictionaries, empty braces are an empty dictionary
print({} == {})
print({1: 'one'} == {1: 'one'})
print({1, 2} == {1: 'one'})
