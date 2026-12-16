# SkyLedger: Event-Sourced Airline Booking

A console booking desk for a small airline, in plain Java with no runtime
dependencies. Staff schedule flights, register passengers, sell and change
seats, cancel with refunds, and redeem loyalty points.

```
Passenger number: P1001
Flight number: SK101
 1  A B C  D E F
 2  A B X  D E F
 3  A B C  D E F
Seat: 2D
Charge 850.00? (y/n): y
Booked T00002, seat 2D. Points: 850
```

## How it stores data

Nothing is saved except a journal of what happened:

```
fb4cb62c  scheduled   SK101  CAI  DXB  2030-06-01T09:00  2030-06-01T12:30  3  85000
34efd86f  registered  P1001  Mona Adel
89ffc27c  booked      T00001 SK101  P1001  2C  85000  0  850
```

Every command checks the rules, appends one event, then applies it. Starting
the program replays the journal through the same `apply` method, so the state
after a restart cannot differ from the state before it.

- **Crash-safe.** An event is flushed to disk before the booking is confirmed.
  If the program dies halfway through a line, that unconfirmed line is dropped
  on the next start.
- **Damage is never ignored.** Each line has a checksum. A changed line stops
  the program with its line number, because skipping an event would silently
  change bookings.
- **One writer.** A file lock stops two copies from selling the same seat.

## Rules

- A seat is sold once, and a passenger can hold one seat per flight.
- Refunds are full with 24 hours' notice, half after that, none after departure.
  Cancelling a flight refunds everyone in full.
- Each whole currency unit paid earns a point. 500 points halve a fare.
  Cancelling returns points spent and takes back points earned.
- Money is whole cents and times are UTC.

## What was wrong with the first version

It no longer compiled: the menu called methods whose parameters had changed.
Everything lived in memory, each passenger object held its own list of seats,
so two passengers could buy the same one, and passengers typed in their own
ticket price. This version is a redesign around the same idea.

## Run it

Requires JDK 17+ and Maven.

```bash
mvn -q test                                        # 12 tests
mvn -q compile
java -cp target/classes airline.Main               # data goes to airline.journal
```

The program assumes a trusted staff desk: it has no logins and takes no card
details.

## Layout

```
Airline    rules, commands, replay          Event     the seven event types and their encoding
Journal    append, checksum, lock, recovery Main      console menus
```

## Licence

© Kareem Pascal, All Rights Reserved (see [LICENSE](LICENSE)).
