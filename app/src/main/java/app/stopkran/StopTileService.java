package app.stopkran;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import java.util.HashSet;
import java.util.Set;

import rikka.shizuku.Shizuku;

public class StopTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        StopEngine engine = StopEngine.get(this);
        tile.setState(Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.tile_label));
        tile.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        StopEngine engine = StopEngine.get(this);
        if (!engine.isAlive() || !engine.hasPermission()) {
            openApp();
            return;
        }
        SharedPreferences prefs = getSharedPreferences("stopkran", MODE_PRIVATE);
        Set<String> exceptions = new HashSet<>(
                prefs.getStringSet("exceptions", new HashSet<String>()));
        final String[] targets = TargetBuilder.targets(this, exceptions);
        Toast.makeText(getApplicationContext(), R.string.toast_stopping, Toast.LENGTH_SHORT).show();
        engine.stop(targets, (ok, raw, stopped) -> {
            int n = stopped == null ? 0 : stopped.length;
            String text = ok
                    ? getResources().getQuantityString(R.plurals.toast_stopped, n, n)
                    : getString(R.string.toast_error, raw);
            new Handler(Looper.getMainLooper()).post(() -> {
                Toast.makeText(getApplicationContext(), text, Toast.LENGTH_SHORT).show();
                updateTile();
            });
        });
    }

    private void openApp() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(pi);
        } else {
            //noinspection deprecation
            startActivityAndCollapse(intent);
        }
    }
}
