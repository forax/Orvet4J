# Python fixture used by the context-manager (`with` statement) tests: managers recording
# the protocol calls into a foreign `Log`, so the recorded events survive the
# Orvet/CPython conversions (an Orvet list would be copied at every crossing).


import sys


class Log:
    """A foreign log of protocol events; the entries survive the conversions."""

    def __init__(self):
        self.events = []

    def record(self, event):
        self.events.append(event)

    def entries(self):
        return tuple(self.events)


class Manager:
    """A named context manager recording its enter and its exit in `log`;
    `__exit__` never suppresses."""

    def __init__(self, name, log):
        self.name = name
        self.log = log

    def __enter__(self):
        self.log.record('enter ' + self.name)
        return self.name + '-value'

    def __exit__(self, exc_type, exc, tb):
        self.log.record('exit ' + self.name + ' ' + ('-' if exc_type is None else exc_type.__name__))
        return False


class Suppressing:
    """A context manager whose `__exit__` returns true on an exceptional exit, requesting
    an exception suppression; Orvet4J does not support suppression and reports it with a
    NotImplementedError instead of resuming after the with."""

    def __init__(self, log):
        self.log = log

    def __enter__(self):
        self.log.record('enter')
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        self.log.record('exit ' + ('-' if exc_type is None else exc_type.__name__))
        return exc_type is not None


class ValueErrorSuppressor:
    """A context manager whose `__exit__` returns true only for the `ValueError` exceptions
    of the suite, requesting a suppression; Orvet4J does not support suppression and reports
    it with a NotImplementedError instead of resuming after the with."""

    def __enter__(self):
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        return exc_type is not None and issubclass(exc_type, ValueError)


class TruthyExit:
    """A context manager whose `__exit__` returns a truthy non-boolean value."""

    def __enter__(self):
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        return "suppressed"


class FalsyExit:
    """A context manager whose `__exit__` returns a falsy non-boolean value."""

    def __enter__(self):
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        return []


class BoolResult:
    """A truthy/falsy object decided by a custom `__bool__`."""

    def __init__(self, truthy):
        self.truthy = truthy

    def __bool__(self):
        return self.truthy


class BoolExit:
    """A context manager whose `__exit__` returns a `BoolResult`, so the truthiness of the
    exceptional-exit result goes through the `__bool__` protocol."""

    def __init__(self, truthy):
        self.truthy = truthy

    def __enter__(self):
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        return BoolResult(self.truthy)


class LenResult:
    """A truthy/falsy object decided by a custom `__len__`, with no `__bool__`."""

    def __init__(self, length):
        self.length = length

    def __len__(self):
        return self.length


class LenExit:
    """A context manager whose `__exit__` returns a `LenResult`, so the truthiness of the
    exceptional-exit result goes through the `__len__` protocol."""

    def __init__(self, length):
        self.length = length

    def __enter__(self):
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        return LenResult(self.length)


class FailingEnter:
    """`__enter__` raises; `__exit__` must never run."""

    def __init__(self, log):
        self.log = log

    def __enter__(self):
        self.log.record('enter')
        raise ValueError('enter failed')

    def __exit__(self, exc_type, exc, tb):
        self.log.record('exit')
        return False


class FailingExit:
    """`__exit__` raises, replacing whatever exception is in flight."""

    def __enter__(self):
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        raise KeyError('exit failed')


class Mutating:
    """`__enter__` replaces the `__exit__` of the class; the operation resolved before
    entering must be the one invoked."""

    def __init__(self, log):
        self.log = log

    def __enter__(self):
        self.log.record('enter')

        def replacement(manager_self, exc_type, exc, tb):
            self.log.record('replacement-exit')
            return False

        type(self).__exit__ = replacement
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        self.log.record('original-exit')
        return False


class Shadowable:
    """The type defines the special methods; an instance attribute must not shadow them."""

    def __enter__(self):
        return 'from-type'

    def __exit__(self, exc_type, exc, tb):
        return False


class OnlyInstanceMethods:
    """The special methods exist only as instance attributes; the type-level lookup must
    reject the manager instead of honoring the shadowing."""

    def __init__(self):
        self.__enter__ = lambda: 'shadowed'
        self.__exit__ = lambda exc_type, exc, tb: False


# an instance whose attribute shadows the special methods defined by its type: the
# protocol lookup must keep using the methods of the type
shadowing_instance = Shadowable()
shadowing_instance.__enter__ = lambda: 'shadowed'
shadowing_instance.__exit__ = lambda exc_type, exc, tb: False

# an instance whose type defines no special method at all, only its attributes do
only_instance_methods = OnlyInstanceMethods()


class CustomError(Exception):
    """A custom exception with an extra attribute, raised (and retained) by
    `raise_custom_error`; it has no Orvet equivalent, so it crosses the Java
    boundary as a generic exception."""

    def __init__(self, message):
        super().__init__(message)
        self.code = 42


# the exception instances raised by `raise_custom_error` and `raise_value_error`,
# retained so the tests can verify which exception object `__exit__` receives
raised_errors = []


def raise_custom_error():
    """Retains the raised instance in `raised_errors` and raises it."""
    error = CustomError('boom')
    error.code = 42
    raised_errors.append(error)
    raise error


def raise_value_error():
    """Retains a built-in `ValueError` in `raised_errors` and raises it."""
    error = ValueError('boom')
    raised_errors.append(error)
    raise error


class Recording:
    """A context manager recording everything the exceptional exit receives into the
    foreign `log`: the exception type name, the message of the exception, whether a
    traceback is present, whether the exception is one of the instances retained in
    `raised_errors` and the value of the custom attribute `code`; `suppress=True`
    requests an exception suppression (reported as a NotImplementedError by Orvet4J)."""

    def __init__(self, log, suppress=False):
        self.log = log
        self.suppress = suppress

    def __enter__(self):
        self.log.record('enter')
        return 'value'

    def __exit__(self, exc_type, exc, tb):
        if exc_type is None:
            self.log.record('exit -')
            return False
        identical = any(error is exc for error in raised_errors)
        self.log.record('exit %s str=%s tb=%s identical=%s code=%s'
                        % (exc_type.__name__, exc, tb is not None, identical,
                           getattr(exc, 'code', '-')))
        return self.suppress


class ActiveException:
    """Records whether the exception passed to `__exit__` is the active one."""

    def __init__(self, log):
        self.log = log

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        self.log.record('active ' + str(sys.exception() is exc))
        return False


class Reraising:
    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        if exc_type is not None:
            raise


class Replacing:
    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        raise KeyError('replaced')


class ContextRecording:
    def __init__(self, log):
        self.log = log

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        self.log.record(exc_type.__name__ + ' from ' + type(exc.__context__).__name__)
        return False


class _ManagerMeta(type):
    def __enter__(cls):
        return cls

    def __exit__(cls, *args):
        return False


class OnlyMetaclassMethods(metaclass=_ManagerMeta):
    pass


class InheritedStatic(type('Base', (), {
        '__enter__': staticmethod(lambda: 'static-value'),
        '__exit__': staticmethod(lambda *args: False)})):
    pass
