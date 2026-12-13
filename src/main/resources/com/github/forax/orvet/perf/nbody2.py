# Translated from JavaScript

import math
import sys

PI = math.pi
SOLAR_MASS = 4 * PI * PI
DAYS_PER_YEAR = 365.24


def Body(x, y, z, vx, vy, vz, mass):
    return (x, y, z, vx, vy, vz, mass)


def Jupiter():
    return Body(
        4.84143144246472090e+00,
        -1.16032004402742839e+00,
        -1.03622044471123109e-01,
        1.66007664274403694e-03 * DAYS_PER_YEAR,
        7.69901118419740425e-03 * DAYS_PER_YEAR,
        -6.90460016972063023e-05 * DAYS_PER_YEAR,
        9.54791938424326609e-04 * SOLAR_MASS
    )


def Saturn():
    return Body(
        8.34336671824457987e+00,
        4.12479856412430479e+00,
        -4.03523417114321381e-01,
        -2.76742510726862411e-03 * DAYS_PER_YEAR,
        4.99852801234917238e-03 * DAYS_PER_YEAR,
        2.30417297573763929e-05 * DAYS_PER_YEAR,
        2.85885980666130812e-04 * SOLAR_MASS
    )


def Uranus():
    return Body(
        1.28943695621391310e+01,
        -1.51111514016986312e+01,
        -2.23307578892655734e-01,
        2.96460137564761618e-03 * DAYS_PER_YEAR,
        2.37847173959480950e-03 * DAYS_PER_YEAR,
        -2.96589568540237556e-05 * DAYS_PER_YEAR,
        4.36624404335156298e-05 * SOLAR_MASS
    )


def Neptune():
    return Body(
        1.53796971148509165e+01,
        -2.59193146099879641e+01,
        1.79258772950371181e-01,
        2.68067772490389322e-03 * DAYS_PER_YEAR,
        1.62824170038242295e-03 * DAYS_PER_YEAR,
        -9.51592254519715870e-05 * DAYS_PER_YEAR,
        5.15138902046611451e-05 * SOLAR_MASS
    )


def Sun():
    return Body(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, SOLAR_MASS)


bodies = [Sun(), Jupiter(), Saturn(), Uranus(), Neptune()]


def offsetMomentum():
    px = 0.0
    py = 0.0
    pz = 0.0

    for body in bodies:
        px += body[3] * body[6]
        py += body[4] * body[6]
        pz += body[5] * body[6]

    x, y, z, vx, vy, vz, mass = bodies[0]
    bodies[0] = (
        x, y, z,
        -px / SOLAR_MASS,
        -py / SOLAR_MASS,
        -pz / SOLAR_MASS,
        mass
    )


def advance(dt):
    size = len(bodies)

    for i in range(size):
        bodyi = bodies[i]
        xi, yi, zi, vxi, vyi, vzi, massi = bodyi

        for j in range(i + 1, size):
            bodyj = bodies[j]
            xj, yj, zj, vxj, vyj, vzj, massj = bodyj

            dx = xi - xj
            dy = yi - yj
            dz = zi - zj

            d2 = dx * dx + dy * dy + dz * dz
            mag = dt / (d2 * math.sqrt(d2))

            vxi -= dx * massj * mag
            vyi -= dy * massj * mag
            vzi -= dz * massj * mag

            bodies[j] = (
                xj, yj, zj,
                vxj + dx * massi * mag,
                vyj + dy * massi * mag,
                vzj + dz * massi * mag,
                massj
            )

        bodies[i] = (xi, yi, zi, vxi, vyi, vzi, massi)

    for i in range(size):
        x, y, z, vx, vy, vz, mass = bodies[i]
        bodies[i] = (
            x + dt * vx,
            y + dt * vy,
            z + dt * vz,
            vx, vy, vz,
            mass
        )


def energy():
    e = 0.0
    size = len(bodies)

    for i in range(size):
        bodyi = bodies[i]
        xi, yi, zi, vxi, vyi, vzi, massi = bodyi

        e += 0.5 * massi * (
            vxi * vxi + vyi * vyi + vzi * vzi
        )

        for j in range(i + 1, size):
            bodyj = bodies[j]
            xj, yj, zj = bodyj[:3]
            massj = bodyj[6]

            dx = xi - xj
            dy = yi - yj
            dz = zi - zj

            distance = math.sqrt(dx * dx + dy * dy + dz * dz)
            e -= (massi * massj) / distance

    return e


def main(n):
    offsetMomentum()

    print(f"{energy():.9f}")

    for _ in range(n):
        advance(0.01)

    print(f"{energy():.9f}")


#if __name__ == "__main__":
#    main(int(sys.argv[1]))