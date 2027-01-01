# Fixtures for the callback tests: CPython functions receiving an Orvet function
# through JEP and calling it back. The verification of the values crossing the
# boundary happens here, in CPython, so the Orvet callback only returns Orvet values.


def is_callable(callback):
    return callable(callback)


def apply(callback):
    return callback(21, factor=2)


def call_with_no_arguments(callback):
    return callback()


def call_with_several(callback, *args, **kwargs):
    return callback(*args, **kwargs)


def check_keyword_order(callback):
    # the callback captures the keywords in **kwargs and returns the dict; the
    # insertion order of the dictionary must be preserved on both crossings
    result = callback(m=1, a=2, p=3)
    return list(result.keys()) == ["m", "a", "p"]


def check_binding(callback, expected):
    # the callback returns a tuple describing its bound parameters
    return callback(1, 2, 3, 4, d=40, e=50) == expected


def pass_scalars(callback):
    return (callback(None) is None
            and callback(True) is True
            and callback(False) is False
            and callback(2.5) == 2.5
            and callback("hello") == "hello"
            and callback(1267650600228229401496703205376) == 1267650600228229401496703205376
            and callback(...) is ...)


def pass_containers(callback):
    # containers passed as positional arguments must reach the callback as the
    # original Python objects, never copied into Orvet-native collections
    values = [10, 20, 30]
    pair = (1, "two")
    mapping = {"k": 7}
    return (callback(values) is values
            and callback(pair) is pair
            and callback(mapping) is mapping)


def positional_shape(callback):
    # the positional arguments of a callback have an unambiguous shape: no argument,
    # one tuple argument kept as one argument, several arguments in order, and an
    # explicit unpacking delivered as several arguments
    return (callback() == ()
            and callback((1, "two")) == ((1, "two"),)
            and callback(1, 2) == (1, 2)
            and callback(*(3, 4)) == (3, 4))


def single_tuple_argument(callback):
    # a tuple passed as the only positional argument is one argument whose identity
    # is preserved, it is not implicitly unpacked
    pair = (1, "two")
    result = callback(pair)
    return result == (pair,) and result[0] is pair


def check_returned_container(callback, kind, expected):
    # an Orvet container returned by the callback must be a real CPython container
    value = callback()
    return type(value).__name__ == kind and value == expected


def check_returned_foreign(callback, original):
    # the callback returns the foreign object it received: the original Python
    # object must come back, without any copy
    return callback(original) is original


def call_returned_function(callback):
    # the callback returns another Orvet function, callable from CPython
    inner = callback()
    return inner(6, factor=3)


def remember(callback):
    # stores the callback in a module global, for a later call in the same execution
    global stored
    stored = callback


def call_stored(value):
    return stored(value)


def call_with_duplicate(callback):
    try:
        callback(1, a=2)
    except TypeError as error:
        return "multiple values" in str(error)
    return False


def call_with_unexpected_keyword(callback):
    try:
        callback(no_such_parameter=1)
    except TypeError as error:
        return "unexpected keyword" in str(error)
    return False


def call_without_required_arguments(callback):
    try:
        callback()
    except TypeError as error:
        return "missing 2 required positional arguments" in str(error)
    return False


def catch_value_error(callback):
    try:
        callback()
    except ValueError as error:
        return type(error).__name__ == "ValueError" and "boom" in str(error)
    return False


def catch_system_exit(callback):
    try:
        callback()
    except SystemExit as error:
        # the value crossing the JEP boundary is the wrapper of the Java exception,
        # so only the Python exception type is preserved
        return type(error).__name__ == "SystemExit"
    return False


def call_in_thread(callback):
    # the callback is invoked from a Python thread: the runtime rejects the access
    # before any interpreter call happens on that thread
    import threading
    failures = []

    def runner():
        try:
            callback(1)
        except BaseException as error:
            failures.append(str(error))

    thread = threading.Thread(target=runner)
    thread.start()
    thread.join()
    return len(failures) == 1 and "scope" in failures[0]
