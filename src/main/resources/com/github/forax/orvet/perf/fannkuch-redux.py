import sys


def fannkuch(n):
    perm1 = list(range(n))
    perm = [0] * n
    count = [0] * n

    flips = 0
    nperm = 0
    checksum = 0

    r = n

    while r > 0:
        # Initialize permutation counter
        while r != 1:
            count[r - 1] = r
            r -= 1

        # Copy the current permutation
        perm[:] = perm1

        # Count flips and update maximum
        f = 0
        k = perm[0]

        while k != 0:
            i = 0
            while 2 * i < k:
                perm[i], perm[k - i] = perm[k - i], perm[i]
                i += 1

            k = perm[0]
            f += 1

        if f > flips:
            flips = f

        if nperm % 2 == 0:
            checksum += f
        else:
            checksum -= f

        # Generate the next permutation
        more = True

        while more:
            if r == n:
                print(checksum)
                return flips

            p0 = perm1[0]

            i = 0
            while i < r:
                j = i + 1
                perm1[i] = perm1[j]
                i = j

            perm1[r] = p0

            count[r] -= 1

            if count[r] > 0:
                more = False
            else:
                r += 1

        nperm += 1

    return flips


def main():
    n = 12
    print(f"Pfannkuchen({n}) = {fannkuch(n)}")


#if __name__ == "__main__":
#    main()