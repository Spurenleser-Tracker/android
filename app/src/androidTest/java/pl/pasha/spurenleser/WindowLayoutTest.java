package pl.pasha.spurenleser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.material.navigation.NavigationBarView;
import java.lang.reflect.Method;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class WindowLayoutTest {
    private Context prepare() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.getSharedPreferences("service", Context.MODE_PRIVATE).edit().putString("url", "https://example.invalid").commit();
        BackendClient.BASE_URL = "https://example.invalid";
        return context;
    }

    @Test public void screenshotsRemainAllowedWithAppLockAndDialogs() {
        Context context = prepare();
        AppLock.setEnabled(context, true);
        try (ActivityScenario<DashboardActivity> scenario = ActivityScenario.launch(DashboardActivity.class)) {
            scenario.onActivity(activity -> {
                assertEquals(0, activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
                AlertDialog dialog = new AlertDialog.Builder(activity).setMessage("Screenshot test").create();
                activity.showProtectedDialog(dialog);
                assertEquals(0, dialog.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
                activity.dismissProtectedDialogs();
            });
        } finally {
            AppLock.setEnabled(context, false);
        }
    }

    @Test public void bottomSystemInsetIsReservedOnceForGestureAndButtonNavigation() {
        AppLock.setEnabled(prepare(), false);
        try (ActivityScenario<DashboardActivity> scenario = ActivityScenario.launch(DashboardActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Method dashboard = DashboardActivity.class.getDeclaredMethod("dashboard");
                    dashboard.setAccessible(true);
                    dashboard.invoke(activity);
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
                NavigationBarView navigation = findNavigation(activity.findViewById(android.R.id.content));
                assertNotNull(navigation);
                View root = (View) navigation.getParent();
                for (int bottom : new int[]{24, 48, 96, 24}) {
                    WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 24, 0, bottom)).build();
                    ViewCompat.dispatchApplyWindowInsets(root, insets);
                    assertEquals(bottom, root.getPaddingBottom());
                    assertEquals(0, navigation.getPaddingBottom());
                }
            });
        }
    }

    private NavigationBarView findNavigation(View view) {
        if (view instanceof NavigationBarView navigation) return navigation;
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                NavigationBarView found = findNavigation(group.getChildAt(index));
                if (found != null) return found;
            }
        }
        return null;
    }
}
