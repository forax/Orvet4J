# Split a restaurant bill between friends and build labels for the party.
# 'amount' is positional-only (before the '/'), the extras after '*' are keyword-only.

def share(amount, /, people, *, tip=0):
    # the bill itself can not be passed by keyword, the tip can not be passed by position
    return (amount + tip) // people

def label(name, /, *friends, punct="!"):
    message = name
    for friend in friends:
        message = message + " & " + friend
    return message + punct

print("share", share(120, 4))
print("share", share(120, 4, tip=8))
print("share", share(100, people=2, tip=10))
print(label("ann"))
print(label("ann", "bee", "cy"))
print(label("ann", "bee", punct="?"))
