import Toybox.Application;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.Time;

//! Turns the current run into a route. Straight stretches collapse to their
//! end points as they are recorded, so memory stays small and constant.
class Recorder {
    const TOL = 4.0;        // metres a dropped point may lie from the line
    const STEP = 4.0;       // metres between samples
    const HOLD = 12;
    const MAX = 990;

    var pts as Array<Number> = [] as Array<Number>;
    var lat0 as Double = 0.0d;
    var lon0 as Double = 0.0d;
    var length as Float = 0.0;
    private var _hold as Array<Number> = [] as Array<Number>;
    private var _lx as Float = 0.0;
    private var _ly as Float = 0.0;
    private var _step as Float = STEP;
    private var _id as Number = 0;

    function started() as Boolean { return pts.size() > 0; }

    function add(lat as Double, lon as Double) as Void {
        if (!started()) {
            // The saved origin has 1e-7 degree resolution: use the same one here.
            lat0 = Math.round(lat * 1e7d) / 1e7d;
            lon0 = Math.round(lon * 1e7d) / 1e7d;
            pts.add(0);
            return;
        }
        addXY(Geo.toX(lon, lat0, lon0), Geo.toY(lat, lat0));
    }

    function addXY(x as Float, y as Float) as Void {
        var dx = x - _lx;
        var dy = y - _ly;
        var d = Math.sqrt(dx * dx + dy * dy);
        if (d < _step || x.abs() > 32000 || y.abs() > 32000) { return; }
        length = (length + d).toFloat();
        _lx = x;
        _ly = y;
        var p = Geo.pack(Math.round(x).toNumber(), Math.round(y).toNumber());
        if (_hold.size() >= HOLD || bends(p)) {
            pts.add(_hold[_hold.size() - 1]);
            _hold = [] as Array<Number>;
            if (pts.size() >= MAX) { thin(); }
        }
        _hold.add(p);
    }

    //! True if a held point is too far from the line last kept point -> p.
    private function bends(p as Number) as Boolean {
        var a = pts[pts.size() - 1];
        var ax = Geo.px(a);
        var ay = Geo.py(a);
        var dx = Geo.px(p) - ax;
        var dy = Geo.py(p) - ay;
        var l = Math.sqrt(dx * dx + dy * dy);
        for (var i = 0; i < _hold.size(); i++) {
            var hx = Geo.px(_hold[i]) - ax;
            var hy = Geo.py(_hold[i]) - ay;
            var off = l < 1 ? Math.sqrt(hx * hx + hy * hy) : (hx * dy - hy * dx).abs() / l;
            // Behind or beyond the line means the runner doubled back.
            var dot = hx * dx + hy * dy;
            if (off > TOL || dot < 0 || dot > l * l + TOL * l) { return true; }
        }
        return false;
    }

    //! Very long run: halve the points and sample half as often from now on.
    private function thin() as Void {
        var out = [] as Array<Number>;
        for (var i = 0; i < pts.size(); i += 2) { out.add(pts[i]); }
        pts = out;
        _step *= 2;
    }

    //! Saves (or updates) the path; returns its id, or 0 if too short to keep.
    function save(name as String) as Number {
        if (length < 100) { return 0; }
        var all = pts.slice(0, null) as Array<Number>;
        if (_hold.size() > 0) { all.add(_hold[_hold.size() - 1]); }
        var b = new [all.size() * 4]b;
        for (var i = 0; i < all.size(); i++) {
            var p = all[i];
            b[i * 4] = (p >> 24) & 0xFF;
            b[i * 4 + 1] = (p >> 16) & 0xFF;
            b[i * 4 + 2] = (p >> 8) & 0xFF;
            b[i * 4 + 3] = p & 0xFF;
        }
        if (_id == 0) { _id = Time.now().value(); }
        Application.Storage.setValue("p" + _id, b);
        Store.publish([_id, name, length.toNumber(), Math.round(lat0 * 1e7d).toNumber(),
            Math.round(lon0 * 1e7d).toNumber(), 0, true]);
        return _id;
    }
}
