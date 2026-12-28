import Toybox.Lang;
import Toybox.Math;

//! Local metric coordinates: x = metres east, y = metres north of an origin.
//! One point is packed into one Number (x in the high 16 bits, y in the low).
module Geo {
    const M_PER_DEG = 111194.93d;

    function pack(x as Number, y as Number) as Number { return ((x & 0xFFFF) << 16) | (y & 0xFFFF); }
    function px(p as Number) as Number { return p >> 16; }
    function py(p as Number) as Number { return (p << 16) >> 16; }

    function toX(lon as Double, lat0 as Double, lon0 as Double) as Float {
        var d = lon - lon0;
        if (d > 180) { d -= 360; } else if (d < -180) { d += 360; }
        return (d * M_PER_DEG * Math.cos(Math.toRadians(lat0))).toFloat();
    }
    function toY(lat as Double, lat0 as Double) as Float { return ((lat - lat0) * M_PER_DEG).toFloat(); }

    //! Smallest signed difference between two angles in radians.
    function turn(from as Float, to as Float) as Float {
        var d = to - from;
        while (d > Math.PI) { d -= 2 * Math.PI; }
        while (d < -Math.PI) { d += 2 * Math.PI; }
        return d.toFloat();
    }
}

//! Turn directions; right turns are positive, left turns negative.
module Turn {
    const NONE = 0;
    const SLIGHT = 1;
    const NORMAL = 2;
    const SHARP = 3;
    const UTURN = 4;

    function classify(angle as Float) as Number {
        var deg = Math.toDegrees(angle);
        var a = deg.abs();
        var t = a < 40 ? NONE : (a < 60 ? SLIGHT : (a < 120 ? NORMAL : (a < 160 ? SHARP : UTURN)));
        return deg < 0 ? -t : t;
    }

    function name(t as Number) as String {
        var a = t.abs();
        if (a == UTURN) { return "U-turn"; }
        if (a == NONE) { return "Straight on"; }
        var side = t < 0 ? "left" : "right";
        return a == SLIGHT ? "Bear " + side : (a == SHARP ? "Sharp " + side : "Turn " + side);
    }
}

//! A route in memory: points, distance along the route, and one bounding box
//! per block of points so drawing can skip everything outside the screen.
class Route {
    const BLOCK = 16;
    var id as Number;
    var name as String;
    var lat0 as Double;
    var lon0 as Double;
    var pts as Array<Number>;
    var cum as Array<Float>;
    var boxes as Array<Number>;       // minXY, maxXY per block
    var turns as Array<Number>?;      // index, type pairs; null = derive from shape
    var total as Float = 0.0;

    function initialize(entry as Array, raw as ByteArray, turnBytes as ByteArray?, reversed as Boolean) {
        id = entry[Store.E_ID] as Number;
        name = entry[Store.E_NAME] as String;
        lat0 = (entry[Store.E_LAT] as Number).toDouble() / 1e7d;
        lon0 = (entry[Store.E_LON] as Number).toDouble() / 1e7d;
        var n = raw.size() / 4;
        pts = new Array<Number>[n];
        cum = new Array<Float>[n];
        boxes = [] as Array<Number>;
        var o = reversed ? (n - 1) * 4 : 0;
        var step = reversed ? -4 : 4;
        var lx = 0;
        var ly = 0;
        var sum = 0.0;
        var x0 = 32767; var y0 = 32767; var x1 = -32768; var y1 = -32768;
        for (var i = 0; i < n; i++) {
            var p = (raw[o] << 24) | (raw[o + 1] << 16) | (raw[o + 2] << 8) | raw[o + 3];
            o += step;
            var x = p >> 16;
            var y = (p << 16) >> 16;
            if (i > 0) { sum += Math.sqrt((x - lx) * (x - lx) + (y - ly) * (y - ly)); }
            pts[i] = p;
            cum[i] = sum.toFloat();
            lx = x; ly = y;
            if (x < x0) { x0 = x; }
            if (x > x1) { x1 = x; }
            if (y < y0) { y0 = y; }
            if (y > y1) { y1 = y; }
            // Blocks share their end point, so no segment falls between boxes.
            if ((i > 0 && i % BLOCK == 0) || i == n - 1) {
                boxes.add(Geo.pack(x0, y0));
                boxes.add(Geo.pack(x1, y1));
                x0 = x; x1 = x; y0 = y; y1 = y;
            }
        }
        total = sum.toFloat();
        turns = null;
        if (turnBytes != null && turnBytes.size() >= 3) { turns = decodeTurns(turnBytes, n, reversed); }
    }

    //! 3 bytes per turn: point index (16 bit), type + 8.
    private function decodeTurns(b as ByteArray, n as Number, reversed as Boolean) as Array<Number> {
        var out = [] as Array<Number>;
        var count = b.size() / 3;
        for (var k = 0; k < count; k++) {
            var o = (reversed ? count - 1 - k : k) * 3;
            var i = (b[o] << 8) | b[o + 1];
            var t = b[o + 2] - 8;
            if (i >= n) { continue; }
            out.add(reversed ? n - 1 - i : i);
            out.add(reversed && t.abs() != Turn.UTURN ? -t : t);
        }
        return out;
    }

    function size() as Number { return pts.size(); }
}
