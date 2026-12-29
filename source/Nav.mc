import Toybox.Lang;
import Toybox.Math;

//! Follows a position along a route. Work per call is bounded: a short window
//! around the last known place, and a sliced search of the whole route only
//! while the runner is not on it.
class Nav {
    enum { SEEK, ON, OFF, DONE }

    const NEAR = 30.0;          // metres: joined / rejoined the route
    const FAR = 45.0;           // metres: considered off the route
    const OFF_TICKS = 5;        // seconds beyond FAR before saying so
    const AHEAD = 120.0;        // metres of route examined ahead
    const SLICE = 150;          // segments searched per call while lost

    var route as Route;
    var state as Number = SEEK;
    var seg as Number = 0;
    var along as Float = 0.0;
    var dist as Float = 0.0;    // to the route, or to the start while seeking
    var nearX as Float = 0.0;   // closest point on the route
    var nearY as Float = 0.0;
    var turnAt as Number = -1;  // point index of the next turn
    var turnType as Number = 0;

    private var _off as Number = 0;
    private var _scan as Number = 0;
    private var _sBest as Float = 1e9;
    private var _sSeg as Number = 0;
    private var _turnScan as Number = 1;
    private var _turnPos as Number = 0;

    // Result of the latest search().
    private var _cost as Float = 0.0;
    private var _d as Float = 0.0;
    private var _seg as Number = 0;
    private var _along as Float = 0.0;
    private var _nx as Float = 0.0;
    private var _ny as Float = 0.0;

    function initialize(r as Route) { route = r; }

    function remaining() as Float { return route.total - along; }

    function toTurn() as Float { return turnAt < 0 ? -1.0 : route.cum[turnAt] - along; }

    function update(x as Float, y as Float) as Void {
        if (state == DONE) { return; }
        var last = route.size() - 2;
        if (state == ON) {
            var from = seg > 2 ? seg - 2 : 0;
            search(x, y, from, last, along + AHEAD, along, 0.2);
            take();
            if (dist > FAR) {
                _off++;
                if (_off >= OFF_TICKS) { state = OFF; restart(); }
            } else {
                _off = 0;
                if (route.total - along < 15 && dist < NEAR) { state = DONE; along = route.total; turnAt = -1; return; }
            }
        } else {
            // Prefer the start of the route when joining for the first time.
            if (state == SEEK) {
                search(x, y, 0, last, 100.0, 0.0, 0.0);
                if (_d < NEAR) { join(); findTurn(); return; }
                var sx = x - Geo.px(route.pts[0]);
                var sy = y - Geo.py(route.pts[0]);
                dist = Math.sqrt(sx * sx + sy * sy).toFloat();
                nearX = Geo.px(route.pts[0]).toFloat();
                nearY = Geo.py(route.pts[0]).toFloat();
            } else {
                // Same place on the route: rejoin there rather than elsewhere.
                search(x, y, seg > 2 ? seg - 2 : 0, last, along + AHEAD, along, 0.0);
                if (_d < NEAR) { join(); findTurn(); return; }
                dist = _d; nearX = _nx; nearY = _ny;
            }
            var end = _scan + SLICE - 1;
            if (end > last) { end = last; }
            search(x, y, _scan, end, 1e9, along, 0.01);
            if (_cost < _sBest) { _sBest = _cost; _sSeg = _seg; }
            _scan = end + 1;
            if (_scan > last) {
                // The runner moved during a sliced search: measure again.
                var s = _sSeg;
                restart();
                search(x, y, s, s, 1e9, along, 0.0);
                if (_d < NEAR) { join(); }
                else if (state == OFF && _d < dist) { dist = _d; nearX = _nx; nearY = _ny; }
            }
        }
        if (state == ON) { findTurn(); }
    }

    private function restart() as Void { _scan = 0; _sBest = 1e9; }

    private function join() as Void {
        take();
        state = ON;
        _off = 0;
        restart();
        turnAt = -1;
        _turnScan = seg + 1;
        _turnPos = 0;
    }

    private function take() as Void {
        seg = _seg; along = _along; dist = _d; nearX = _nx; nearY = _ny;
    }

    //! Closest point on segments from..to, stopping where the route is past
    //! maxAlong. "bias" penalises places far along the route from "ref", which
    //! keeps out-and-back and crossing routes on the correct leg.
    private function search(x as Float, y as Float, from as Number, to as Number,
                            maxAlong as Float, ref as Float, bias as Float) as Void {
        var pts = route.pts;
        var cum = route.cum;
        _cost = 1e9;
        _d = 1e9;
        var p = pts[from];
        var ax = p >> 16;
        var ay = (p << 16) >> 16;
        for (var i = from; i <= to; i++) {
            if (i > from && cum[i] > maxAlong) { break; }
            p = pts[i + 1];
            var bx = p >> 16;
            var by = (p << 16) >> 16;
            var dx = bx - ax;
            var dy = by - ay;
            var l2 = dx * dx + dy * dy;
            var f = l2 == 0 ? 0.0 : ((x - ax) * dx + (y - ay) * dy) / l2;
            if (f < 0) { f = 0.0; } else if (f > 1) { f = 1.0; }
            var nx = ax + f * dx;
            var ny = ay + f * dy;
            var d = Math.sqrt((x - nx) * (x - nx) + (y - ny) * (y - ny));
            var a = cum[i] + f * (cum[i + 1] - cum[i]);
            var c = d + bias * (a - ref).abs();
            if (c < _cost) {
                _cost = c.toFloat(); _d = d.toFloat(); _seg = i; _along = a.toFloat();
                _nx = nx.toFloat(); _ny = ny.toFloat();
            }
            ax = bx;
            ay = by;
        }
    }

    //! Direction of the route around the runner, or null where it folds back.
    function direction() as Float? {
        var x = [0.0, 0.0] as Array<Float>;
        var y = [0.0, 0.0] as Array<Float>;
        for (var k = 0; k < 2; k++) {
            var a = along + (k == 0 ? -7 : 7);
            if (a < 0) { a = 0.0; } else if (a > route.total) { a = route.total; }
            var i = seg;
            while (i > 0 && route.cum[i] > a) { i--; }
            while (i < route.size() - 2 && route.cum[i + 1] < a) { i++; }
            var p = route.pts[i];
            var q = route.pts[i + 1];
            var l = route.cum[i + 1] - route.cum[i];
            var f = l > 0 ? (a - route.cum[i]) / l : 0.0;
            x[k] = (Geo.px(p) + f * (Geo.px(q) - Geo.px(p))).toFloat();
            y[k] = (Geo.py(p) + f * (Geo.py(q) - Geo.py(p))).toFloat();
        }
        var dx = x[1] - x[0];
        var dy = y[1] - y[0];
        return dx * dx + dy * dy < 9 ? null : Math.atan2(dx, dy).toFloat();
    }

    //! After the runner went their own way: look for the route again, here first.
    function resume() as Void {
        if (state != ON) { return; }
        state = OFF;
        turnAt = -1;
        restart();
    }

    //! Keeps turnAt on the first turn ahead. Turns come from the phone when it
    //! supplied them, otherwise from the shape of the route, a few points per call.
    private function findTurn() as Void {
        if (turnAt >= 0 && route.cum[turnAt] < along - 5) { turnAt = -1; }
        if (turnAt >= 0) { return; }
        var t = route.turns;
        if (t != null) {
            while (_turnPos < t.size() && route.cum[t[_turnPos]] < along - 5) { _turnPos += 2; }
            if (_turnPos < t.size()) { turnAt = t[_turnPos]; turnType = t[_turnPos + 1]; }
            return;
        }
        var last = route.size() - 1;
        for (var n = 0; n < 40 && _turnScan < last; n++) {
            var a = angleAt(_turnScan);
            if (Turn.classify(a) != Turn.NONE) {
                // Several points can describe one corner: use the sharpest.
                var best = _turnScan;
                var limit = route.cum[_turnScan] + 25;
                var j = _turnScan + 1;
                while (j < last && route.cum[j] < limit) {
                    var b = angleAt(j);
                    if (b.abs() > a.abs()) { a = b; best = j; }
                    j++;
                }
                _turnScan = j;
                if (route.cum[best] >= along - 5) {
                    turnAt = best;
                    turnType = Turn.classify(a);
                    return;
                }
            } else {
                _turnScan++;
            }
        }
    }

    //! Change of direction at a point, measured over about 20 m each side.
    function angleAt(i as Number) as Float {
        var cum = route.cum;
        var a = i - 1;
        while (a > 0 && i - a < 8 && cum[i] - cum[a] < 20) { a--; }
        var b = i + 1;
        var last = route.size() - 1;
        while (b < last && b - i < 8 && cum[b] - cum[i] < 20) { b++; }
        return Geo.turn(bearing(a, i), bearing(i, b));
    }

    private function bearing(i as Number, j as Number) as Float {
        var p = route.pts[i];
        var q = route.pts[j];
        return Math.atan2(Geo.px(q) - Geo.px(p), Geo.py(q) - Geo.py(p)).toFloat();
    }
}
