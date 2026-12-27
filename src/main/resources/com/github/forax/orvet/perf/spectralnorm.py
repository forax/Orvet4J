
import sys
import math


def a(i, j):
    return (i + j) * (i + j + 1) // 2 + i + 1


def times(v, u, transpose=False):
    n = len(u)

    for i in range(n):
        vi = 0.0
        for j in range(n):
            if transpose:
                vi += u[j] / a(j, i)
            else:
                vi += u[j] / a(i, j)
        v[i] = vi


def a_times_transp(v, u):
    x = [0.0] * len(u)
    times(x, u, False)
    times(v, x, True)


def main():
    n = 5500

    u = [1.0] * n
    v = [0.0] * n

    for _ in range(10):
        a_times_transp(v, u)
        a_times_transp(u, v)

    vBv = 0.0
    vv = 0.0

    for i in range(n):
        vi = v[i]
        vBv += u[i] * vi
        vv += vi * vi

    print(f"{math.sqrt(vBv / vv):.9f}")


#if __name__ == "__main__":
#    main()
