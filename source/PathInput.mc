import Toybox.Lang;
import Toybox.WatchUi;

//! A data field only receives taps; swipes and buttons stay with the Run app.
class PathInput extends WatchUi.InputDelegate {
    private var _field as PathField;
    function initialize(f as PathField) {
        InputDelegate.initialize();
        _field = f;
    }
    function onTap(e as WatchUi.ClickEvent) as Boolean {
        var c = e.getCoordinates();
        return _field.tapped(c[0], c[1]);
    }
}
