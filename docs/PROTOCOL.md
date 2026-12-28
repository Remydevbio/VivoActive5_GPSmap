# Phone to watch protocol, version 1

This is the contract for the Android companion app. `tools/gpx2watch.py` is a
working reference encoder (`--json` writes the exact messages).

The phone sends dictionaries with the Connect IQ Mobile SDK (`sendMessage`).
The watch wakes a short background service for each one, stores it and replies.
**Send the next message only after the reply to the previous one.** The Run
activity does not need to be open. The phone is not needed during the run.

| Message | Fields | Meaning |
|---|---|---|
| `route` | `t v id name len lat lon pts turns maps` | Starts a transfer. `v`=1 |
| `map` | `t id i d` | Map part `i`, 0 to `maps`-1 |
| `end` | `t id sel` | Publishes the route; selects it unless `sel` is false |
| `list` | `t` | Reply contains `sel` and `routes`: `[id, name, metres, recordedOnWatch]` |
| `sel` | `t id` | Selects a saved route |
| `del` | `t id` | Deletes a saved route |

Replies are `{t, id, ok: true}` (plus `i` for `map`) or `{t, ok: false, err}`.
`err`: `format`, `version`, `id`, `order`, `missing`, `unknown`, `type`, `store`.
On an error, restart from `route`. A half-sent route is never visible.

## Fields

- `id`: 1 to 2^31-1. Reusing an id replaces that route.
- `name`: up to 24 characters. `len`: metres.
- `lat`, `lon`: origin in degrees x 1e7, best at the centre of the route.
- `pts`, `turns`, `d`: standard base64.

Coordinates are metres east (x) and north (y) of the origin:

    x = (lon - lon0) * 111194.93 * cos(lat0)
    y = (lat - lat0) * 111194.93

## Binary formats (big endian)

**pts**: 2 to 1000 points, each `int16 x, int16 y`. Limit: 32 km from the origin.

**turns** (optional, may be empty): `uint16 pointIndex, uint8 type + 8` per turn.
Types: 0 straight, 1 slight, 2 normal, 3 sharp, 4 U-turn; negative = left.
Without turns the watch works them out from the shape of the route. Sending the
turns of a routing engine is better, because it knows the junctions.

**d**: up to 12 parts of at most 6000 bytes, each a list of whole cells:

    int16 cellX, int16 cellY, uint16 bodyLength, body

A cell covers 250 x 250 m from (cellX*250, cellY*250). The body is a list of shapes:

    uint8 kind << 5 | pointCount (2-31), then pointCount x (uint8 x, uint8 y)

Point values are metres inside the cell, 0 to 250. Shapes are cut at cell borders.

- Lines: 0 path, 1 street, 2 main road, 3 water, 4 railway.
- Areas, filled, 3 or more points without repeating the first: 5 building, 6 green, 7 lake.

Areas come before the lines of a cell, buildings last among them. RunPath 0.1.0 on
the watch skips areas, so the protocol version is still 1.

Keep one map below 48 KB: it stays in memory during the run.
