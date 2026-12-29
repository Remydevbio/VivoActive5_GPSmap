import Toybox.Lang;
import Toybox.Math;

//! Direction of travel, worked out only from where the runner has been. The
//! watch's own heading follows its compass, so it swings with the arm.
class Course {
    const GAP = 2.5;        // metres between remembered positions
    const KEEP = 6;         // how many, so about the last 15 m
    const LEAST = 8.0;      // metres of movement that give a direction
    const JUMP = 40.0;      // metres between two fixes: the signal was lost
    const ALIGN = 1.22;     // radians (70 degrees): still running along the route
    const DEAD = 0.22;      // smaller changes than this do not turn the map

    var shown as Float = 0.0;                  // radians clockwise from north
    private var _px as Array<Float> = [] as Array<Float>;
    private var _py as Array<Float> = [] as Array<Float>;
    private var _known as Boolean = false;
    private var _s as Float = 0.0;             // smoothed direction as a vector
    private var _c as Float = 1.0;
    private var _turning as Boolean = false;

    //! Forgets the positions, not the direction: another origin is used from now on.
    function clear() as Void {
        _px = [] as Array<Float>;
        _py = [] as Array<Float>;
    }

    //! "along" is the direction of the route here, or null when not on a route.
    //! It is used while the runner moves that way: it has no GPS noise.
    function update(x as Float, y as Float, moving as Boolean, along as Float?) as Void {
        var to = null as Float?;
        if (moving) {
            var n = _px.size();
            var step = n == 0 ? 0.0 : far(x - _px[n - 1], y - _py[n - 1]);
            if (step > JUMP) { clear(); n = 0; }
            if (n == 0 || step >= GAP) {
                _px.add(x);
                _py.add(y);
                if (n >= KEEP) {
                    _px = _px.slice(1, null) as Array<Float>;
                    _py = _py.slice(1, null) as Array<Float>;
                }
            }
            var dx = x - _px[0];
            var dy = y - _py[0];
            if (far(dx, dy) >= LEAST) { to = Math.atan2(dx, dy).toFloat(); }
        }
        if (along != null && (to == null ? !_known : Geo.turn(to, along).abs() < ALIGN)) { to = along; }
        if (to == null) { return; }
        var k = _known ? 0.5 : 1.0;
        _s = (_s * (1 - k) + Math.sin(to) * k).toFloat();
        _c = (_c * (1 - k) + Math.cos(to) * k).toFloat();
        var h = Math.atan2(_s, _c).toFloat();
        var off = Geo.turn(shown, h).abs();
        if (!_known || off > DEAD) { _turning = true; }
        if (_turning) { shown = h; }
        if (off < 0.03) { _turning = false; }
        _known = true;
    }

    private function far(dx as Float, dy as Float) as Float { return Math.sqrt(dx * dx + dy * dy).toFloat(); }
}
