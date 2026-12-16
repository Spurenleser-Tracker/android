package pl.pasha.spurenleser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.material.navigation.NavigationBarView;
import java.lang.reflect.Method;
import org.json.JSONObject;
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

    @Test public void launcherUsesAdaptiveNavigationSymbol() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.graphics.drawable.AdaptiveIconDrawable icon =
                (android.graphics.drawable.AdaptiveIconDrawable) context.getApplicationInfo().loadIcon(context.getPackageManager());
        assertNotNull(icon.getForeground());
        assertNotNull(icon.getBackground());
        if (android.os.Build.VERSION.SDK_INT >= 33) assertNotNull(icon.getMonochrome());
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

    @Test public void parkingPinOffersBothVisitsAndSelectsTheSecondPoint() {
        AppLock.setEnabled(prepare(), false);
        try (ActivityScenario<DashboardActivity> scenario = ActivityScenario.launch(DashboardActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Method dashboard = DashboardActivity.class.getDeclaredMethod("dashboard");
                    dashboard.setAccessible(true);
                    dashboard.invoke(activity);
                    NavigationBarView navigation = findNavigation(activity.findViewById(android.R.id.content));
                    navigation.setSelectedItemId(R.id.nav_history);
                    String time = "2026-12-10T12:00:00Z";
                    org.json.JSONArray points = new org.json.JSONArray();
                    for (int i = 0; i < 4; i++) points.put(new org.json.JSONArray().put(50).put(20).put(time));
                    java.lang.reflect.Field route = DashboardActivity.class.getDeclaredField("route");
                    route.setAccessible(true);
                    route.set(activity, points);
                    java.lang.reflect.Field stops = DashboardActivity.class.getDeclaredField("stops");
                    stops.setAccessible(true);
                    stops.set(activity, java.util.List.of(new RouteStops.Spot(java.util.List.of(
                            new RouteStops.Stop(50,20,"",time,1),
                            new RouteStops.Stop(50,20,"2026-12-10T11:50:00Z",time,3)), null)));
                    Method pin = DashboardActivity.class.getDeclaredMethod("parkingPin", int.class);
                    pin.setAccessible(true);
                    pin.invoke(activity, 1);
                    java.lang.reflect.Field dialogs = SecureActivity.class.getDeclaredField("dialogs");
                    dialogs.setAccessible(true);
                    java.util.List<?> shown = (java.util.List<?>) dialogs.get(activity);
                    AlertDialog visits = (AlertDialog) shown.get(shown.size() - 1);
                    assertEquals(2, visits.getListView().getCount());
                    visits.getListView().performItemClick(null, 1, 1);
                    java.lang.reflect.Field seek = DashboardActivity.class.getDeclaredField("routeSeek");
                    seek.setAccessible(true);
                    assertEquals(3, ((android.widget.SeekBar) seek.get(activity)).getProgress());
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
            });
        }
    }

    @Test public void batteryFillAndPlugAreMutuallyExclusive() throws Exception {
        AppLock.setEnabled(prepare(), false);
        JSONObject battery = new JSONObject("{\"data\":{\"battery_percent\":42,\"power_source\":\"battery\"}}");
        JSONObject plugged = new JSONObject("{\"data\":{\"battery_percent\":42,\"power_source\":\"external\"}}");
        try (ActivityScenario<DashboardActivity> scenario = ActivityScenario.launch(DashboardActivity.class)) {
            scenario.onActivity(activity -> {
                TextView icon = new TextView(activity);
                activity.powerIcon(icon, battery);
                assertEquals(4200, icon.getCompoundDrawablesRelative()[0].getLevel());
                assertEquals("", icon.getText().toString());
                activity.powerIcon(icon, plugged);
                assertEquals(activity.getString(R.string.external_power), icon.getContentDescription());
                assertEquals(0, icon.getCompoundDrawablesRelative()[0].getLevel());
                assertEquals("", icon.getText().toString());
                activity.powerIcon(icon, null);
                assertEquals(activity.getString(R.string.battery_level_unknown_detail), icon.getContentDescription());
            });
        }
    }

    @SuppressWarnings("unchecked")
    @Test public void viewerSeesOnlyReportedMotionAndNoOwnerControls() {
        AppLock.setEnabled(prepare(), false);
        try (ActivityScenario<DashboardActivity> scenario = ActivityScenario.launch(DashboardActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Method dashboard = DashboardActivity.class.getDeclaredMethod("dashboard");
                    dashboard.setAccessible(true);
                    dashboard.invoke(activity);
                    Method selection = DashboardActivity.class.getDeclaredMethod("selection");
                    selection.setAccessible(true);
                    java.lang.reflect.Field selected = DashboardActivity.class.getDeclaredField("selected");
                    selected.setAccessible(true);
                    selected.set(activity, "demo");
                    java.util.List<JSONObject> devices = (java.util.List<JSONObject>) field(activity,"devices");
                    devices.add(new JSONObject().put("id","demo").put("access","viewer").put("connectivity","online"));
                    java.util.Map<String,JSONObject> batteries = (java.util.Map<String,JSONObject>) field(activity,"batteries");
                    TextView motion = (TextView) field(activity,"compactMotion");
                    for (String mode : java.util.List.of("moving","energy_save","stationary","unknown")) {
                        batteries.put("demo",new JSONObject().put("data",new JSONObject().put("tracking_mode",mode)));
                        selection.invoke(activity);
                        assertEquals(mode.equals("moving") || mode.equals("stationary") ? View.VISIBLE : View.GONE, motion.getVisibility());
                        assertEquals(View.GONE, ((View) field(activity,"ownerActions")).getVisibility());
                    }
                } catch (ReflectiveOperationException | org.json.JSONException error) {
                    throw new AssertionError(error);
                }
            });
        }
    }

    private Object field(DashboardActivity activity,String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = DashboardActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(activity);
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
