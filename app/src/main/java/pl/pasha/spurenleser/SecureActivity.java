package pl.pasha.spurenleser;

import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public abstract class SecureActivity extends AppCompatActivity {
    private final List<Dialog> dialogs = new ArrayList<>();
    private final List<Dialog> pendingDialogs = new ArrayList<>();
    private boolean interactive;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (AppLock.locked(this)) setContentVisible(false);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        if (isFinishing()) return;
        if (AppLock.locked(this)) {
            startActivity(new Intent(this, UnlockActivity.class));
            return;
        }
        interactive = true;
        setContentVisible(true);
        removeDismissedDialogs();
        dialogs.forEach(Dialog::show);
        List<Dialog> pending = new ArrayList<>(pendingDialogs);
        pendingDialogs.clear();
        pending.forEach(this::showProtectedDialog);
    }

    @Override protected void onPause() {
        interactive = false;
        if (AppLock.enabled(this)) {
            setContentVisible(false);
            removeDismissedDialogs();
            dialogs.forEach(Dialog::hide);
        }
        super.onPause();
    }

    @Override protected void onDestroy() {
        dismissProtectedDialogs();
        super.onDestroy();
    }

    final void showProtectedDialog(AlertDialog.Builder builder) {
        showProtectedDialog(builder.create());
    }

    final void showProtectedDialog(Dialog dialog) {
        if (isFinishing() || isDestroyed()) return;
        if (!interactive || AppLock.locked(this)) {
            pendingDialogs.add(dialog);
            return;
        }
        removeDismissedDialogs();
        dialogs.add(dialog);
        dialog.show();
    }

    final void dismissProtectedDialogs() {
        pendingDialogs.clear();
        List<Dialog> open = new ArrayList<>(dialogs);
        dialogs.clear();
        open.forEach(Dialog::dismiss);
    }

    private void removeDismissedDialogs() {
        dialogs.removeIf(dialog -> dialog.getWindow().getDecorView().getParent() == null);
    }

    private void setContentVisible(boolean visible) {
        findViewById(android.R.id.content).setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
    }
}
