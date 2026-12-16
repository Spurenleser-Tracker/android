package pl.pasha.spurenleser;

import android.annotation.SuppressLint;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import androidx.appcompat.app.AlertDialog;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class DashboardActivity extends SecureActivity {
    final BackendClient api = new BackendClient();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final List<JSONObject> devices = new ArrayList<>();
    private final Map<String, JSONObject> positions = new HashMap<>();
    private RealtimeClient realtime;
    private final Map<String, PositionTrail> trails = new HashMap<>();
    private final Runnable liveRefresh = new Runnable() {
        @Override public void run() {
            if (!resumed || token.isEmpty() || closed) return;
            if (loading) { timer.postDelayed(this, 200); return; }
            loadDevices(false);
        }
    };
    private void startRealtime() {
        stopRealtime();
        if (!resumed || token.isEmpty()) return;
        realtime = new RealtimeClient(BackendClient.BASE_URL, token, () -> {
            timer.removeCallbacks(liveRefresh);
            timer.postDelayed(liveRefresh, 150);
        }, () -> {
            new KeyStore(this,"spurenleser-account-v1","account_session").remove(BackendClient.BASE_URL);
            login();
        });
    }
    private void stopRealtime() {
        if (realtime != null) { realtime.stop(); realtime = null; }
        timer.removeCallbacks(liveRefresh);
    }
    private final Map<String, JSONObject> batteries = new HashMap<>();
    private LinearLayout root;
    private TextView status, detail, routeTime;
    private LinearLayout routeTools, ownerActions, nativeActions;
    private JSONArray places = new JSONArray();
    private final AccountTools tools = new AccountTools(this);
    private SeekBar routeSeek;
    private Button select;
    private View routeButton;
    private FrameLayout mapFrame;
    private LinearLayout mapControls;
    private LinearLayout topOverlay, bottomOverlay;
    private ImageButton mapMenu;
    private GoogleTrackerMap googleMap;
    private CoordinatorLayout mapCanvas;
    private ScrollView devicesPage;
    private LinearLayout deviceList;
    private NestedScrollView sheet;
    private FrameLayout trackerOverlay;
    private com.google.android.material.navigation.NavigationBarView navigation;
    private boolean landscape;
    private TextView screenTitle, telemetry;
    private LinearLayout historyActions, deviceActions, compactHeader, compactState;
    private TextView compactPower, compactMotion, compactContact;
    private Button historyDay;
    private Button emptyAdd;
    private int currentPage = R.id.nav_map, restoredPage = R.id.nav_map;
    private String restoredDevice = "", restoredEvent = "";
    private List<String> routeIds = List.of();
    private boolean restoreRoute, restoreTracker;
    private boolean started;
    private WebView map;
    private AccountPanel account, profilePanel;
    private String token = "", selected = "";
    private volatile boolean closed;
    private boolean loading, mapReady, resumed;
    private String routeSummary = "", syncSummary = "";
    private int generation;
    private Instant from = Instant.now().minus(Duration.ofDays(1)), to = Instant.now();
    private JSONArray route = new JSONArray();
    private List<RouteStops.Spot> stops = new ArrayList<>();
    private Button stopsButton, playButton;
    private boolean playing;
    private volatile int routeVersion;
    private final Runnable advance = new Runnable() {
        @Override public void run() {
            if (!playing) return;
            if (routeSeek.getProgress() < routeSeek.getMax()) routePoint(routeSeek.getProgress() + 1);
            if (routeSeek.getProgress() == routeSeek.getMax()) pauseRoute();
            else timer.postDelayed(this, 800);
        }
    };
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (resumed && !token.isEmpty()) { if (!loading) loadDevices(false); timer.postDelayed(this, 30000); }
        }
    };
    static boolean hasSession(Context context) {
        try {
            String value = new KeyStore(context, "spurenleser-account-v1", "account_session").load(BackendClient.BASE_URL);
            return value != null && Instant.parse(new JSONObject(value).getString("expires_at")).isAfter(Instant.now());
        } catch (Exception error) { return false; }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        syncSummary = getString(R.string.loading_trackers);
        if(state!=null) {
            restoredPage=state.getInt("destination",R.id.nav_map); restoredDevice=state.getString("selected_device","");
            from=Instant.ofEpochMilli(state.getLong("history_from",from.toEpochMilli())); to=Instant.ofEpochMilli(state.getLong("history_to",to.toEpochMilli()));
            restoredEvent=state.getString("history_event","");
            restoreRoute=state.getBoolean("restore_route",false); restoreTracker=state.getBoolean("tracker_open",false);
        }
        if(!getSharedPreferences("service",MODE_PRIVATE).contains("url")) {
            root();button(root,getString(R.string.language),this::languageSettings);label(root,getString(R.string.spurenleser_server),28);label(root,getString(R.string.first_specify_the_server_that_hosts_your_account),16);button(root,getString(R.string.set_server_address),this::serverSettings);serverSettings();
        }else login();
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    LinearLayout column() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private void root() {
        root = column(); root.setBackgroundColor(tone(com.google.android.material.R.attr.colorSurface)); setContentView(root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()); return insets;
        });
    }
    private TextView label(LinearLayout parent, String value, int size) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(tone(com.google.android.material.R.attr.colorOnSurface));
        view.setPadding(dp(16),dp(6),dp(16),dp(6)); parent.addView(view); return view;
    }
    Button button(LinearLayout parent, String value, Runnable action) {
        Button view = new MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle); view.setText(value); view.setAllCaps(false); view.setMinHeight(dp(48));
        view.setOnClickListener(v -> action.run()); LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2); params.setMargins(dp(16),dp(4),dp(16),dp(4)); parent.addView(view,params); return view;
    }
    private MaterialButton action(LinearLayout parent,String text,int icon,Runnable run) {
        MaterialButton view=new MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        view.setStrokeWidth(0); view.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        view.setMinWidth(0); view.setMinimumWidth(0); view.setPadding(dp(16),0,dp(16),0); view.setInsetTop(0); view.setInsetBottom(0);
        view.setIconResource(icon); view.setIconSize(dp(24)); view.setIconPadding(dp(12)); view.setIconGravity(MaterialButton.ICON_GRAVITY_START);
        view.setText(text); view.setAllCaps(false); view.setTextSize(14); view.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        view.setTextColor(tone(com.google.android.material.R.attr.colorOnSurface));
        view.setIconTint(android.content.res.ColorStateList.valueOf(tone(com.google.android.material.R.attr.colorOnSurfaceVariant)));
        view.setContentDescription(text); view.setTooltipText(text);
        parent.addView(view,new LinearLayout.LayoutParams(-1,dp(48)));
        view.setOnClickListener(v -> run.run());return view;
    }
    private ImageButton icon(LinearLayout parent,int drawable,Runnable action) {
        ImageButton view = new ImageButton(this); view.setImageResource(drawable); view.setImageTintList(android.content.res.ColorStateList.valueOf(tone(com.google.android.material.R.attr.colorOnSurfaceVariant))); view.setBackgroundResource(android.R.drawable.list_selector_background); view.setOnClickListener(v -> action.run()); parent.addView(view); return view;
    }
    private void login() {
        stopRealtime(); trails.clear(); places = new JSONArray();
        dismissProtectedDialogs(); closeTracker();
        generation++; loading = false; token = ""; selected = ""; clearRoute(); devices.clear(); positions.clear(); batteries.clear();
        timer.removeCallbacks(refresh);
        if (account != null) { account.close(); account = null; }
        closeMap();
        root(); ScrollView scroll = new ScrollView(this); root.addView(scroll);
        LinearLayout form = column(); form.setPadding(dp(24),dp(32),dp(24),dp(24)); scroll.addView(form);
        label(form, "Spurenleser", 16);
        button(form,getString(R.string.language),this::languageSettings);
        button(form,getString(R.string.server)+BackendClient.BASE_URL,this::serverSettings);
        account = new AccountPanel(this, form, false, value -> { token = value; dashboard(); }, this::login);
    }
    private int tone(int attribute) { return MaterialColors.getColor(this,attribute,"Spurenleser"); }
    private void dashboard() {
        if (account != null) { account.close(); account = null; }
        root();
        landscape=getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout dashboardBody=root;
        if(landscape) {
            root.setOrientation(LinearLayout.HORIZONTAL); dashboardBody=column(); root.addView(dashboardBody,new LinearLayout.LayoutParams(0,-1,1));
        }
        topOverlay = column(); dashboardBody.addView(topOverlay);
        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); topOverlay.addView(bar);
        ImageButton profile = icon(bar,R.drawable.ic_menu,this::accountMenu); describe(profile,getString(R.string.app_menu));
        screenTitle = label(bar,getString(R.string.devices),20); screenTitle.setTypeface(null,android.graphics.Typeface.BOLD);
        screenTitle.setLayoutParams(new LinearLayout.LayoutParams(0,dp(56),1)); screenTitle.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton add=icon(bar,R.drawable.ic_add,this::claim); describe(add,getString(R.string.add_tracker));
        status = label(topOverlay,getString(R.string.loading_trackers),12); status.setTextColor(tone(com.google.android.material.R.attr.colorOnSurfaceVariant));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout content = new FrameLayout(this); dashboardBody.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        mapCanvas = new CoordinatorLayout(this); content.addView(mapCanvas,new FrameLayout.LayoutParams(-1,-1));
        mapFrame = new FrameLayout(this);
        CoordinatorLayout.LayoutParams mapParams=new CoordinatorLayout.LayoutParams(-1,-1);
        mapCanvas.addView(mapFrame,mapParams);
        sheet = new NestedScrollView(this); sheet.setFillViewport(false); sheet.setClipToPadding(false); round(sheet);
        bottomOverlay = column(); bottomOverlay.setPadding(0,0,0,dp(24)); sheet.addView(bottomOverlay,new android.view.ViewGroup.LayoutParams(-1,-2));
        compactHeader = column(); round(compactHeader);
        CoordinatorLayout.LayoutParams summaryParams=new CoordinatorLayout.LayoutParams(landscape?dp(360):-1,-2);
        summaryParams.gravity=Gravity.TOP|Gravity.START; summaryParams.setMargins(dp(16),dp(16),dp(16),0);
        mapCanvas.addView(compactHeader,summaryParams);
        mapControls = column(); round(mapControls); mapControls.setPadding(0,dp(4),0,dp(4));
        int[][] controls={{R.drawable.ic_my_location,R.string.my_location},{R.drawable.ic_tracker,R.string.go_to_tracker},{R.drawable.ic_directions,R.string.route_to_tracker},{R.drawable.ic_add,R.string.zoom_in},{R.drawable.ic_remove,R.string.zoom_out}};
        Runnable[] controlActions={this::myLocation,this::focusTracker,this::routeToTracker,() -> zoom(true),() -> zoom(false)};
        for(int i=0;i<controls.length;i++) {
            ImageButton control=icon(mapControls,controls[i][0],controlActions[i]); String text=getString(controls[i][1]);
            control.setScaleType(ImageView.ScaleType.FIT_CENTER); control.setPadding(dp(12),dp(12),dp(12),dp(12)); control.setContentDescription(text); control.setTooltipText(text); control.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        }
        CoordinatorLayout.LayoutParams controlParams=new CoordinatorLayout.LayoutParams(-2,-2);
        controlParams.gravity=Gravity.TOP|Gravity.END; controlParams.setMargins(0,dp(96),dp(16),0);
        mapCanvas.addView(mapControls,controlParams);
        LinearLayout titleRow = new LinearLayout(this); titleRow.setGravity(Gravity.CENTER_VERTICAL); compactHeader.addView(titleRow);
        mapMenu=icon(titleRow,R.drawable.ic_menu,this::accountMenu); mapMenu.setContentDescription(getString(R.string.app_menu)); mapMenu.setTooltipText(getString(R.string.app_menu));
        mapMenu.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        select = button(titleRow,getString(R.string.tracker),this::openTracker);
        LinearLayout.LayoutParams titleParams=new LinearLayout.LayoutParams(0,-2,1); titleParams.setMargins(dp(8),0,0,0); select.setLayoutParams(titleParams);
        ((MaterialButton)select).setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        select.setTextColor(tone(com.google.android.material.R.attr.colorOnSurface)); select.setTextSize(landscape?16:18); ((MaterialButton)select).setStrokeWidth(0);
        select.setPadding(dp(8),0,dp(8),0);
        select.setGravity(Gravity.START|Gravity.CENTER_VERTICAL); select.setSingleLine(true); select.setEllipsize(android.text.TextUtils.TruncateAt.END);
        compactPower = label(titleRow,"",14);
        compactState = new LinearLayout(this); compactState.setGravity(Gravity.CENTER_VERTICAL); titleRow.addView(compactState);
        compactMotion = label(compactState,"",13);
        compactContact = label(compactState,"",13);
        for(TextView indicator:new TextView[]{compactPower,compactMotion,compactContact}) {
            indicator.setPadding(dp(6),dp(8),dp(6),dp(8)); indicator.setSingleLine(true);
        }
        compactState.setPadding(0,0,dp(10),0);
        historyDay = button(titleRow,getString(R.string.history_period),() -> showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.show_route))
            .setItems(new String[]{getString(R.string.last_24_hours),getString(R.string.last_two_days),getString(R.string.last_week),getString(R.string.today),getString(R.string.yesterday),getString(R.string.choose_period)},(dialog,index) -> {if(index<3)recentRoute(new int[]{1,2,7}[index]);else if(index<5)dayRoute(index-3);else period();})));
        LinearLayout.LayoutParams dayParams=new LinearLayout.LayoutParams(-2,-2); dayParams.setMargins(0,0,dp(16),0); historyDay.setLayoutParams(dayParams);
        ((MaterialButton)historyDay).setStrokeWidth(0); ((MaterialButton)historyDay).setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        historyDay.setContentDescription(getString(R.string.choose_a_day_or_route_period));
        compactHeader.setPadding(0,0,0,0);
        compactHeader.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {mapInsets();layoutTrackerOverlay();});
        detail = label(bottomOverlay,getString(R.string.waiting_for_coordinates),14);
        telemetry = label(bottomOverlay,"",12); telemetry.setTextColor(tone(com.google.android.material.R.attr.colorOnSurfaceVariant));
        historyActions = column(); compactHeader.addView(historyActions,new LinearLayout.LayoutParams(-1,-2));
        routeButton = button(bottomOverlay,getString(R.string.choose_period),this::period); routeButton.setVisibility(View.GONE);
        routeTools = column(); historyActions.addView(routeTools);
        routeTime = label(routeTools,getString(R.string.choose_a_period_to_view_the_route),14);
        routeSeek = new SeekBar(this); routeSeek.setMinimumHeight(dp(48)); routeSeek.setContentDescription(getString(R.string.choose_a_route_point_by_time));
        routeTools.addView(routeSeek,new LinearLayout.LayoutParams(-1,dp(48)));
        routeTools.setTooltipText(getString(R.string.the_line_connects_gps_points_gaps_mean_missing_data));
        LinearLayout playback = new LinearLayout(this);
        routeTools.addView(playback);
        playButton = button(playback,getString(R.string.play_route),this::toggleRoute);
        stopsButton = button(playback,getString(R.string.stops),this::chooseStop);
        for (Button item : new Button[]{playButton, stopsButton}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,-2,1);
            params.setMargins(dp(4),0,dp(4),0);
            item.setLayoutParams(params);
        }
        stopsButton.setVisibility(View.GONE);
        routeSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) { pauseRoute(); }
            public void onStopTrackingTouch(SeekBar bar) { }
            public void onProgressChanged(SeekBar bar,int progress,boolean user) {
                JSONArray point = route.optJSONArray(progress);
                if (point != null) { badge(routeTime,R.drawable.ic_point_time,shortTime(point.optString(2)),getString(R.string.route_point_time_and_number)); if (mapReady && user) { if (googleMap != null) googleMap.point(progress); else map.evaluateJavascript("routePoint("+progress+")",null); } }
            }
        });
        emptyAdd=button(compactHeader,getString(R.string.add_tracker),this::claim);
        deviceActions=column(); deviceActions.setPadding(0,dp(landscape?8:24),0,0); bottomOverlay.addView(deviceActions);
        action(deviceActions,getString(R.string.go_to_tracker),R.drawable.ic_tracker,this::focusTracker);
        action(deviceActions,getString(R.string.refresh),R.drawable.ic_refresh,() -> loadDevices(false));
        ownerActions=column();
        deviceActions.addView(ownerActions);
        action(ownerActions,getString(R.string.sharing),android.R.drawable.ic_menu_share,() -> tools.sharing(selected));
        action(ownerActions,getString(R.string.rename),android.R.drawable.ic_menu_edit,() -> renameTracker(selected));
        nativeActions = column();
        ownerActions.addView(nativeActions);
        action(nativeActions,getString(R.string.settings),android.R.drawable.ic_menu_manage,this::trackerSettings);
        action(nativeActions,getString(R.string.commands),android.R.drawable.ic_menu_send,this::commands);
        action(nativeActions,"SMS",android.R.drawable.ic_dialog_email,() -> sms("",""));
        action(nativeActions,getString(R.string.diagnostics),android.R.drawable.ic_menu_info_details,this::diagnostics);
        MaterialButton remove = action(ownerActions,getString(R.string.remove_tracker),android.R.drawable.ic_menu_delete,this::deleteTracker);
        remove.setIconTint(android.content.res.ColorStateList.valueOf(tone(androidx.appcompat.R.attr.colorError)));
        remove.setTextColor(tone(androidx.appcompat.R.attr.colorError));
        devicesPage = new ScrollView(this); deviceList = column(); deviceList.setPadding(0,dp(8),0,dp(24)); devicesPage.addView(deviceList); content.addView(devicesPage,new FrameLayout.LayoutParams(-1,-1));
        navigation = landscape?new com.google.android.material.navigationrail.NavigationRailView(this):new BottomNavigationView(this);
        if(landscape) {
            ((com.google.android.material.navigationrail.NavigationRailView)navigation).setMenuGravity(Gravity.CENTER);
        }
        // The root already reserves system bar insets in both orientations.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(navigation,(view,insets) -> insets);
        navigation.setPadding(0,0,0,0);
        navigation.setLabelVisibilityMode(com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_LABELED);
        navigation.getMenu().add(0,R.id.nav_map,0,getString(R.string.map)).setIcon(R.drawable.ic_tracker);
        navigation.getMenu().add(0,R.id.nav_history,1,getString(R.string.history)).setIcon(R.drawable.ic_route);
        navigation.getMenu().add(0,R.id.nav_devices,2,getString(R.string.devices)).setIcon(R.drawable.ic_devices);
        if(landscape)root.addView(navigation,new LinearLayout.LayoutParams(dp(96),-1));
        else root.addView(navigation,new LinearLayout.LayoutParams(-1,-2));
        navigation.setOnItemSelectedListener(item -> { showPage(item.getItemId()); return true; });
        selected=restoredDevice; navigation.setSelectedItemId(restoredPage); showPage(restoredPage); openMap(); loadDevices(true); startRealtime(); timer.removeCallbacks(refresh); timer.postDelayed(refresh,30000);
    }
    private void setStatus(String text) {
        status.setText(text); status.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
    }
    private void showPage(int page) {
        closeTracker();
        if (page != R.id.nav_history) pauseRoute();
        currentPage=page;
        setStatus(page==R.id.nav_history && !routeSummary.isEmpty()?routeSummary:syncSummary);
        boolean mapPage=page!=R.id.nav_devices;
        screenTitle.setVisibility(mapPage?View.GONE:View.VISIBLE);
        screenTitle.setText(page==R.id.nav_history?getString(R.string.history):getString(R.string.devices));
        ((android.view.ViewGroup)status.getParent()).removeView(status);
        topOverlay.setVisibility(mapPage?View.GONE:View.VISIBLE);
        mapMenu.setVisibility(mapPage?View.VISIBLE:View.GONE);
        if(mapPage)compactHeader.addView(status,new LinearLayout.LayoutParams(-1,-2));
        else topOverlay.addView(status,new LinearLayout.LayoutParams(-1,-2));
        mapCanvas.setVisibility(page==R.id.nav_devices?View.GONE:View.VISIBLE); devicesPage.setVisibility(page==R.id.nav_devices?View.VISIBLE:View.GONE);
        historyActions.setVisibility(page==R.id.nav_history?View.VISIBLE:View.GONE);
        telemetry.setVisibility(View.VISIBLE);
        compactState.setVisibility(page==R.id.nav_history?View.GONE:View.VISIBLE);
        compactPower.setVisibility(page==R.id.nav_history?View.GONE:View.VISIBLE);
        historyDay.setVisibility(page==R.id.nav_history?View.VISIBLE:View.GONE);
        if(page==R.id.nav_devices)renderDevices();
        else { selection(); draw(false); compactHeader.post(this::mapInsets); }
    }
    private void zoom(boolean in) {
        if(!mapReady)return;
        if(googleMap!=null)googleMap.zoom(in); else map.evaluateJavascript(in?"map.zoomIn()":"map.zoomOut()",null);
    }
    private void myLocation() {
        if(checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION},21);
            return;
        }
        android.location.LocationManager manager=getSystemService(android.location.LocationManager.class);
        android.location.Location best=null;
        for(String provider:manager.getProviders(true)) {
            @SuppressLint("MissingPermission") android.location.Location last=manager.getLastKnownLocation(provider);
            if(last!=null && (best==null || last.getTime()>best.getTime()))best=last;
        }
        if(best!=null)showMe(best);
        if(best!=null && System.currentTimeMillis()-best.getTime()<120000)return;
        String provider=manager.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)?android.location.LocationManager.GPS_PROVIDER
                :manager.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)?android.location.LocationManager.NETWORK_PROVIDER:null;
        if(provider==null) { if(best==null)Toast.makeText(this,getString(R.string.location_unavailable),Toast.LENGTH_LONG).show(); return; }
        boolean known=best!=null;
        currentLocation(manager,provider,location -> { if(location!=null)showMe(location); else if(!known)Toast.makeText(this,getString(R.string.location_unavailable),Toast.LENGTH_LONG).show(); });
    }
    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private void currentLocation(android.location.LocationManager manager,String provider,Consumer<android.location.Location> result) {
        if(Build.VERSION.SDK_INT>=30) { manager.getCurrentLocation(provider,null,getMainExecutor(),result::accept); return; }
        manager.requestSingleUpdate(provider,result::accept,Looper.getMainLooper());
    }
    private void showMe(android.location.Location location) {
        if(!mapReady)return;
        if(navigation.getSelectedItemId()==R.id.nav_devices)navigation.setSelectedItemId(R.id.nav_map);
        if(googleMap!=null)googleMap.showMe(location.getLatitude(),location.getLongitude());
        else map.evaluateJavascript("showMe("+location.getLatitude()+","+location.getLongitude()+")",null);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if(code!=21)return;
        for(int grant:grants) if(grant==android.content.pm.PackageManager.PERMISSION_GRANTED) { myLocation(); return; }
        Toast.makeText(this,getString(R.string.location_permission_needed),Toast.LENGTH_LONG).show();
    }
    private void routeToTracker() {
        JSONObject point=selected.isEmpty()?null:positions.get(selected); JSONObject data=point==null?null:point.optJSONObject("data");
        if(data==null || !data.has("latitude")) { Toast.makeText(this,getString(R.string.no_coordinates_yet),Toast.LENGTH_SHORT).show(); return; }
        android.net.Uri uri=android.net.Uri.parse("https://www.google.com/maps/dir/?api=1&travelmode=driving&destination="+data.optDouble("latitude")+","+data.optDouble("longitude"));
        try { startActivity(new Intent(Intent.ACTION_VIEW,uri)); }
        catch(ActivityNotFoundException error) { Toast.makeText(this,getString(R.string.no_maps_app),Toast.LENGTH_LONG).show(); }
    }
    private void focusTracker() {
        if(selected.isEmpty())return;
        if(navigation.getSelectedItemId()!=R.id.nav_map)navigation.setSelectedItemId(R.id.nav_map);
        closeTracker();
        if(mapReady) { if(googleMap!=null)googleMap.focus(selected); else map.evaluateJavascript("focusDevice("+JSONObject.quote(selected)+")",null); }
    }
    private void openTracker() {
        if(selected.isEmpty())return;
        if(trackerOverlay!=null) {closeTracker();return;}
        LinearLayout menu=column(); menu.setPadding(0,dp(8),0,dp(8));
        action(menu,getString(R.string.choose_tracker),R.drawable.ic_devices,() -> {closeTracker();chooseDevice();});
        for(View item:new View[]{detail,telemetry,deviceActions}) {
            if(item.getParent() instanceof android.view.ViewGroup parent)parent.removeView(item);
            menu.addView(item,new LinearLayout.LayoutParams(-1,-2));
        }
        deviceActions.setPadding(0,dp(8),0,0);
        if(sheet.getParent() instanceof android.view.ViewGroup parent)parent.removeView(sheet);
        sheet.removeAllViews(); sheet.addView(menu,new android.view.ViewGroup.LayoutParams(-1,-2));
        trackerOverlay=new FrameLayout(this);
        trackerOverlay.setElevation(dp(2));
        trackerOverlay.setOnClickListener(v -> closeTracker());
        trackerOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mapCanvas.addView(trackerOverlay,new CoordinatorLayout.LayoutParams(-1,-1));
        sheet.setClickable(true);
        sheet.setElevation(dp(8));
        trackerOverlay.addView(sheet);
        layoutTrackerOverlay();
        sheet.setFocusableInTouchMode(true); sheet.requestFocus(); sheet.post(() -> sheet.scrollTo(0,0));
    }
    private void layoutTrackerOverlay() {
        if(trackerOverlay==null)return;
        int top=compactHeader.getBottom()+dp(8);
        int height=Math.max(0,mapCanvas.getHeight()-top-dp(16));
        sheet.measure(View.MeasureSpec.makeMeasureSpec(compactHeader.getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.AT_MOST));
        FrameLayout.LayoutParams layout=new FrameLayout.LayoutParams(compactHeader.getWidth(),sheet.getMeasuredHeight(),Gravity.TOP|Gravity.START);
        layout.topMargin=top;
        layout.setMarginStart(dp(16));
        sheet.setLayoutParams(layout);
    }
    private void closeTracker() {
        if(trackerOverlay==null)return;
        trackerOverlay.removeView(sheet);
        mapCanvas.removeView(trackerOverlay);
        trackerOverlay=null;
    }
    private void trackerSettings() {
        if(selected.isEmpty()) { Toast.makeText(this,getString(R.string.add_a_tracker_first),Toast.LENGTH_SHORT).show(); return; }
        for (JSONObject device : devices) {
            if (selected.equals(device.optString("id")) && !"viewer".equals(device.optString("access"))) {
                startActivity(new Intent(this,MainActivity.class).putExtra("device_id",selected).putExtra("sim_phone",device.optString("sim_phone","")));
                return;
            }
        }
    }
    private void accountMenu() {
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle("Spurenleser")
                .setItems(new String[]{getString(R.string.profile),getString(R.string.places),getString(R.string.accept_invite),getString(R.string.app_settings)},
                        (dialog,index) -> {
                            switch (index) {
                                case 0 -> profile();
                                case 1 -> tools.places();
                                case 2 -> tools.accept();
                                default -> applicationSettings();
                            }
                        }));
    }
    private void renderDevices() {
        deviceList.removeAllViews();
        if(devices.isEmpty()) {
            label(deviceList,getString(R.string.add_your_first_tracker),20);
            label(deviceList,getString(R.string.connect_it_via_bluetooth_to_see_its_location_on),14);
            button(deviceList,getString(R.string.add_tracker),this::claim); return;
        }
        LinearLayout row=null;
        for(int index=0;index<devices.size();index++) {
            JSONObject device=devices.get(index); String id=device.optString("id");
            if(!landscape || index%2==0) {row=new LinearLayout(this);deviceList.addView(row,new LinearLayout.LayoutParams(-1,-2));}
            LinearLayout card=column(); card.setPadding(0,dp(4),0,dp(8));
            android.graphics.drawable.GradientDrawable background=new android.graphics.drawable.GradientDrawable();
            background.setColor(tone(com.google.android.material.R.attr.colorSurfaceContainerLow)); background.setCornerRadius(dp(16));
            background.setStroke(dp(1),tone(id.equals(selected)?androidx.appcompat.R.attr.colorPrimary:com.google.android.material.R.attr.colorOutlineVariant)); card.setBackground(background);
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);params.setMargins(dp(8),dp(6),dp(8),dp(6));row.addView(card,params);
            String connectivity=device.optString("connectivity");
            label(card,connectivity.equals("offline")?getString(R.string.offline):connectivity.equals("online")?getString(R.string.online):connectivity.equals("never_seen")?getString(R.string.never_connected):getString(R.string.unknown_connectivity),13);
            LinearLayout heading=new LinearLayout(this); heading.setGravity(Gravity.CENTER_VERTICAL);card.addView(heading);
            MaterialButton title=new MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
            title.setStrokeWidth(0);title.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
            title.setText(name(device));title.setAllCaps(false);title.setTextSize(16);title.setTextColor(tone(com.google.android.material.R.attr.colorOnSurface));
            title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            title.setIconResource(R.drawable.ic_tracker);title.setIconSize(dp(24));title.setIconTint(android.content.res.ColorStateList.valueOf(tone(androidx.appcompat.R.attr.colorPrimary)));
            title.setContentDescription(name(device)+getString(R.string.open_on_map));title.setOnClickListener(v -> showDeviceOnMap(id));
            heading.addView(title,new LinearLayout.LayoutParams(0,dp(56),1));
            ImageButton more=icon(heading,R.drawable.ic_more,() -> deviceMenu(device));
            more.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));more.setContentDescription(getString(R.string.actions)+name(device));more.setTooltipText(getString(R.string.actions_detail));
            LinearLayout indicators=new LinearLayout(this);indicators.setGravity(Gravity.CENTER_VERTICAL);card.addView(indicators);
            JSONObject point=positions.get(id),battery=batteries.get(id);
            TextView age=label(indicators,"",13);age.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            String ageText=point==null?getString(R.string.no_point):positionAge(point);
            badge(age,R.drawable.ic_point_time,ageText,point==null?getString(R.string.no_coordinates_yet):getString(R.string.last_coordinate)+ageText);
            powerIcon(label(indicators,"",13),battery);
        }
        if(landscape && devices.size()%2!=0)row.addView(new View(this),new LinearLayout.LayoutParams(0,0,1));
    }
    private void showDeviceOnMap(String id) {
        selectDevice(id);selection();draw(false);navigation.setSelectedItemId(R.id.nav_map);focusTracker();
    }
    private void deviceMenu(JSONObject device) {
        String id=device.optString("id");
        if ("viewer".equals(device.optString("access"))) {
            showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(R.string.viewer_access)
                    .setItems(new String[]{getString(R.string.on_map)},(dialog,index) -> showDeviceOnMap(id)));
            return;
        }
        if (device.has("protocol")) {
            showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(name(device))
                    .setItems(new String[]{getString(R.string.on_map), getString(R.string.rename),
                            getString(R.string.external_setup), getString(R.string.sharing), getString(R.string.remove_tracker)}, (dialog, index) -> {
                        switch (index) {
                            case 0 -> showDeviceOnMap(id);
                            case 1 -> renameTracker(id);
                            case 2 -> startActivity(new Intent(this,SmsSetupActivity.class).putExtra("device",device.toString()));
                            case 3 -> tools.sharing(id);
                            case 4 -> {
                                selectDevice(id);
                                selection();
                                renderDevices();
                                deleteTracker();
                            }
                            default -> { }
                        }
                    }));
            return;
        }
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(name(device)).setItems(new String[]{getString(R.string.on_map),getString(R.string.rename),getString(R.string.settings),getString(R.string.profiles),getString(R.string.commands),"SMS",getString(R.string.diagnostics),getString(R.string.remove_tracker),getString(R.string.sharing)},(dialog,index) -> {
            if(index==1) {
                renameTracker(id);
                return;
            }
            selectDevice(id);
            selection();renderDevices();
            switch(index) {
                case 0 -> showDeviceOnMap(id);
                case 2 -> trackerSettings();
                case 3 -> profiles();
                case 4 -> commands();
                case 5 -> sms("","");
                case 6 -> diagnostics();
                case 7 -> deleteTracker();
                case 8 -> tools.sharing(id);
                default -> { }
            }
        }));
    }
    private void renameTracker(String id) {
        JSONObject device=devices.stream().filter(item -> id.equals(item.optString("id"))).findFirst().orElse(null);
        if(device==null)return;
        LinearLayout form=column();
        form.setPadding(dp(24),dp(8),dp(24),0);
        TextInputLayout input=new TextInputLayout(this);
        input.setHint(getString(R.string.tracker_name));
        input.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        TextInputEditText name=new TextInputEditText(input.getContext());
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setSingleLine(true);
        name.setText(device.optString("name"));
        name.setSelectAllOnFocus(true);
        input.addView(name,new LinearLayout.LayoutParams(-1,-2));
        form.addView(input,new LinearLayout.LayoutParams(-1,-2));
        AlertDialog dialog=new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.rename_tracker)).setView(form)
                .setNegativeButton(getString(R.string.cancel),null).setPositiveButton(getString(R.string.save),null).create();
        dialog.setOnShowListener(ignored -> {
            Button save=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button cancel=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            name.requestFocus();
            save.setOnClickListener(view -> {
                String value=name.getText().toString().trim();
                if(value.isEmpty() || value.getBytes(StandardCharsets.UTF_8).length>100) {
                    input.setError(value.isEmpty()?getString(R.string.enter_a_name):getString(R.string.shorten_the_name_to_100_bytes));
                    return;
                }
                if(loading) {
                    input.setError(getString(R.string.wait_for_data_to_load_and_try_again));
                    return;
                }
                input.setError(null);
                save.setEnabled(false);
                cancel.setEnabled(false);
                name.setEnabled(false);
                dialog.setCancelable(false);
                run(session -> {
                    JSONObject renamed=api.request("POST","/v1/devices/"+encode(id)+"/name",session,new JSONObject().put("name",value));
                    return () -> {
                        for(int index=0;index<devices.size();index++) {
                            if(id.equals(devices.get(index).optString("id"))) {
                                devices.set(index,renamed);
                                break;
                            }
                        }
                        selection();
                        if(currentPage==R.id.nav_devices)renderDevices();
                        draw(false);
                        dialog.dismiss();
                    };
                },error -> {
                    String message=getString(R.string.could_not_save_the_name_try_again);
                    if(error instanceof BackendClient.Failure failure) {
                        if(failure.status==404)message=getString(R.string.tracker_is_no_longer_available);
                        else if(failure.code.equals("invalid_device_name"))message=getString(R.string.enter_a_name_up_to_100_bytes);
                    }
                    input.setError(message);
                    save.setEnabled(true);
                    cancel.setEnabled(true);
                    name.setEnabled(true);
                    dialog.setCancelable(true);
                });
            });
        });
        showProtectedDialog(dialog);
    }
    private void diagnostics() {
        if(selected.isEmpty())return;
        String device=selected;
        run(session -> {
            JSONArray events=api.request("GET","/v1/devices/"+encode(device)+"/diagnostics?limit=20",session,null).optJSONArray("events");
            StringBuilder text=new StringBuilder();
            if(events!=null)for(int i=0;i<events.length();i++) {JSONObject event=events.getJSONObject(i);text.append(time(event.optString("received_at"))).append(" · ").append(diagnosticText(event)).append("\n\n");}
            return () -> showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.tracker_diagnostics)).setMessage(text.length()==0?getString(R.string.no_diagnostic_events_yet):text.toString()).setPositiveButton(getString(R.string.close),null));
        });
    }
    private String diagnosticText(JSONObject event) {
        JSONObject data=event.optJSONObject("data"); if(data==null)return getString(R.string.device_event);
        return switch(event.optString("type")) {
            case "power_change" -> data.optString("to").equals("external")?getString(R.string.external_power_connected):getString(R.string.power_source_changed)+(data.optString("to").equals("battery")?getString(R.string.battery):getString(R.string.unknown));
            case "boot" -> getString(R.string.device_started_firmware)+data.optString("firmware",getString(R.string.unknown_detail));
            case "modem_recovery" -> getString(R.string.reconnecting)+(data.optString("phase").equals("start")?getString(R.string.started):data.optBoolean("at_ready")?getString(R.string.modem_responding):getString(R.string.modem_did_not_respond));
            case "upload_status" -> getString(R.string.uploading_data)+(data.optInt("result")==1?getString(R.string.confirmed_events)+data.optInt("acknowledged"):getString(R.string.no_confirmation_retry_in)+data.optInt("next_retry_seconds")+getString(R.string.s));
            case "diagnostics" -> data.optString("stage").equals("sleep")?getString(R.string.sleep)+data.optInt("seconds")+getString(R.string.s):getString(R.string.gps_search)+data.optInt("gnss_search_ms")/1000+getString(R.string.s_detail)+(data.optBoolean("queue_valid")?getString(R.string.queued)+data.optInt("queue_records")+getString(R.string.events):getString(R.string.unknown_queue_size));
            default -> getString(R.string.device_event);
        };
    }
    private void round(View view) {
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable(); background.setColor(tone(com.google.android.material.R.attr.colorSurface)); background.setCornerRadius(dp(20)); view.setBackground(background); view.setElevation(dp(1));
    }
    private void describe(View view,String text) {
        view.setContentDescription(text); view.setTooltipText(text); LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(56),dp(56)); params.setMargins(dp(3),0,dp(3),0); view.setLayoutParams(params);
    }
    private void languageSettings() {
        String[] tags = {"", "en", "ru", "uk", "de"};
        String selectedLanguage = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags();
        int checked = java.util.Arrays.asList(tags).indexOf(selectedLanguage);
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(R.string.language)
                .setSingleChoiceItems(new String[]{getString(R.string.language_system), "English", "Русский", "Українська", "Deutsch"}, Math.max(0, checked), (dialog, index) -> {
                    dialog.dismiss();
                    androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tags[index]));
                }).setNegativeButton(R.string.cancel, null));
    }
    private void applicationSettings() {
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.app_settings)).setItems(new String[]{getString(R.string.map_provider), getString(R.string.app_server), getString(R.string.fingerprint_sign_in_detail) + (AppLock.enabled(this) ? getString(R.string.enabled) : getString(R.string.disabled)), getString(R.string.about_map_and_data), getString(R.string.language)},(dialog,index)->{
            if(index==0)providers();
            else if(index==1)serverSettings();
            else if(index==4)languageSettings();
            else if(index==2)startActivity(new Intent(this,UnlockActivity.class).putExtra(UnlockActivity.CHANGE_SETTING,true));
            else showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.map_and_data)).setMessage(getString(R.string.map_tiles_require_internet_the_map_shows_the_last)).setPositiveButton(getString(R.string.got_it),null));
        }));
    }
    private void sms(String before,String id) {
        if(selected.isEmpty()){Toast.makeText(this,getString(R.string.choose_a_tracker_first),Toast.LENGTH_SHORT).show();return;}
        String device=selected;
        run(session -> {
            JSONObject page=api.request("GET","/v1/devices/"+encode(device)+"/sms?before="+encode(before)+"&id="+encode(id),session,null);
            JSONArray items=page.getJSONArray("messages");String[] labels=new String[items.length()];
            for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);String text=item.optString("text");labels[i]=item.optString("sender",getString(R.string.unknown_sender))+" · "+item.optString("received_at")+"\n"+text.substring(0,Math.min(text.length(),90));}
            return () -> {AlertDialog.Builder dialog=new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.tracker_sms));
                if(labels.length==0)dialog.setMessage(getString(R.string.no_received_messages_yet));else dialog.setItems(labels,(d,index)->{JSONObject item=items.optJSONObject(index);String part=item.optInt("total",1)>1?getString(R.string.part)+item.optInt("part")+getString(R.string.of)+item.optInt("total")+"\n\n":"";showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(item.optString("sender","SMS")).setMessage(part+item.optString("text")).setPositiveButton(getString(R.string.close),null));});
                if(!page.optString("next_before").isEmpty())dialog.setNeutralButton(getString(R.string.earlier),(d,w)->sms(page.optString("next_before"),page.optString("next_id")));
                showProtectedDialog(dialog.setNegativeButton(getString(R.string.close),null));};
        });
    }
    private void deleteTracker() {
        if(selected.isEmpty())return;String device=selected;
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.remove_tracker_detail)).setMessage(getString(R.string.this_will_remove_tracker)+device+getString(R.string.all_its_coordinates_sms_and_commands_the_server_will)).setNegativeButton(getString(R.string.cancel),null).setPositiveButton(getString(R.string.remove),(d,w)->run(session->{api.request("DELETE","/v1/devices/"+encode(device),session,null);return ()->{selectDevice("");selection();draw(false);loadDevices(true);};})));
    }
    private void commands() {
        if(selected.isEmpty()){Toast.makeText(this,getString(R.string.choose_a_tracker_first),Toast.LENGTH_SHORT).show();return;}
        String device=selected;
        run(session -> {
            JSONArray items=api.request("GET","/v1/devices/"+encode(device)+"/commands",session,null).optJSONArray("commands");
            StringBuilder history=new StringBuilder(getString(R.string.delivery_on_the_next_tracker_connection));
            if(items!=null)for(int i=items.length()-1;i>=0;i--){JSONObject item=items.getJSONObject(i);String state=item.optString("state");history.append("\n").append(item.optString("text")).append(" — ").append(state.equals("queued")?getString(R.string.awaiting_delivery):state.equals("completed")?getString(R.string.completed):getString(R.string.failed)).append("\n").append(item.optString("result")).append("\n");}
            return () -> showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.tracker_commands)).setMessage(history.toString()).setPositiveButton(getString(R.string.new_command),(d,w)->chooseCommand(device)).setNeutralButton(getString(R.string.refresh),(d,w)->commands()).setNegativeButton(getString(R.string.close),null));
        });
    }
    private static final int[] TIMING_LABELS={R.string.timing_ext_record,R.string.timing_ext_moving_record,R.string.timing_ext_send,
        R.string.timing_bat_record,R.string.timing_bat_send_every,R.string.timing_low_record,R.string.timing_low_send_every,R.string.timing_low_battery};
    private void profileError(Exception error) {
        String code=error instanceof BackendClient.Failure failure?failure.code:"";
        Toast.makeText(this,switch(code) {
            case "invalid_profile" -> getString(R.string.invalid_profile);
            case "too_many_profiles" -> getString(R.string.too_many_profiles);
            case "profile_not_found" -> getString(R.string.profile_not_found);
            default -> getString(R.string.could_not_load_data_check_your_internet_connection_and);
        },Toast.LENGTH_LONG).show();
    }
    private void profiles() {
        if(selected.isEmpty()){Toast.makeText(this,getString(R.string.choose_a_tracker_first),Toast.LENGTH_SHORT).show();return;}
        String device=selected;
        run(session -> {
            JSONArray list=api.request("GET","/v1/profiles",session,null).optJSONArray("profiles");
            JSONObject settings=api.request("GET","/v1/devices/"+encode(device)+"/commands",session,null).optJSONObject("settings");
            long[] current=settings==null?null:TimingProfiles.fromSnapshot(settings.optString("result"));
            JSONArray profiles=list==null?new JSONArray():list;
            return () -> showProfiles(device,profiles,current);
        },this::profileError);
    }
    private void showProfiles(String device,JSONArray profiles,long[] current) {
        LinearLayout layout=column(); layout.setPadding(0,dp(8),0,0);
        String active=null;
        String[] items=new String[profiles.length()];
        for(int i=0;i<profiles.length();i++) {
            JSONObject profile=profiles.optJSONObject(i); boolean on=TimingProfiles.same(current,profile.optJSONObject("timing"));
            if(on)active=profile.optString("name");
            items[i]=profile.optString("name")+(on?" · "+getString(R.string.active_profile):"");
        }
        label(layout,current==null?getString(R.string.profile_unknown):active!=null?getString(R.string.active_profile)+": "+active:getString(R.string.custom_profile),14);
        ListView list=new ListView(this); list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,items));
        layout.addView(list,new LinearLayout.LayoutParams(-1,dp(56)*Math.max(1,Math.min(items.length,6))));
        AlertDialog dialog=new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.profiles)).setView(layout)
            .setPositiveButton(getString(R.string.new_profile),(d,w)->editProfile(device,null)).setNegativeButton(getString(R.string.close),null).create();
        list.setOnItemClickListener((parent,view,index,id)->{dialog.dismiss();profileActions(device,profiles.optJSONObject(index));});
        showProtectedDialog(dialog);
    }
    private void profileActions(String device,JSONObject profile) {
        String id=profile.optString("id");
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(profile.optString("name")).setItems(new String[]{getString(R.string.apply_profile),getString(R.string.edit_profile),getString(R.string.delete_profile)},(d,index)->{
            switch(index) {
                case 0 -> run(session -> {api.request("POST","/v1/devices/"+encode(device)+"/profile",session,new JSONObject().put("profile_id",id));return () -> Toast.makeText(this,getString(R.string.profile_queued),Toast.LENGTH_LONG).show();},this::profileError);
                case 1 -> editProfile(device,profile);
                case 2 -> showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.delete_profile)).setMessage(profile.optString("name"))
                    .setPositiveButton(getString(R.string.delete_profile),(x,y)->run(session -> {api.request("DELETE","/v1/profiles/"+encode(id),session,null);return this::profiles;},this::profileError))
                    .setNegativeButton(getString(R.string.cancel),null));
                default -> { }
            }
        }));
    }
    private void editProfile(String device,JSONObject profile) {
        LinearLayout form=column(); form.setPadding(dp(24),dp(8),dp(24),0);
        EditText name=field(form,getString(R.string.profile_name),false);
        JSONObject timing=profile==null?null:profile.optJSONObject("timing");
        long[] defaults={30,10,600,300,4,900,4,50};
        name.setText(profile==null?"":profile.optString("name"));
        EditText[] values=new EditText[TimingProfiles.FIELDS.length];
        for(int i=0;i<values.length;i++) {
            values[i]=field(form,getString(TIMING_LABELS[i]),false); values[i].setInputType(InputType.TYPE_CLASS_NUMBER);
            values[i].setText(String.valueOf(timing==null?defaults[i]:timing.optLong(TimingProfiles.FIELDS[i],defaults[i])));
        }
        label(form,getString(R.string.profile_hint),14);
        AlertDialog dialog=new MaterialAlertDialogBuilder(this).setTitle(profile==null?getString(R.string.new_profile):getString(R.string.edit_profile)).setView(scroll(form))
            .setNegativeButton(getString(R.string.cancel),null).setPositiveButton(getString(R.string.save),null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String text=name.getText().toString().trim(); boolean ok=!text.isEmpty() && text.length()<=40;
            name.setError(ok?null:getString(R.string.invalid_profile));
            String[] entered=new String[values.length];
            for(int i=0;i<values.length;i++) {
                entered[i]=values[i].getText().toString().trim();
                boolean valid=TimingProfiles.valid(i,entered[i]); ok&=valid;
                values[i].setError(valid?null:TimingProfiles.LIMITS[i][0]+"–"+TimingProfiles.LIMITS[i][1]);
            }
            if(!ok)return;
            run(session -> {
                JSONObject body=new JSONObject().put("name",text).put("timing",TimingProfiles.timing(entered));
                if(profile==null)api.request("POST","/v1/profiles",session,body); else api.request("PUT","/v1/profiles/"+encode(profile.optString("id")),session,body);
                return () -> {dialog.dismiss();profiles();};
            },this::profileError);
        }));
        showProtectedDialog(dialog);
    }
    private void chooseCommand(String device) {
        String[] commands={"STATUS","LOC","GET CONFIG","GET NETWORK"};
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.send_command)).setItems(new String[]{getString(R.string.status),getString(R.string.last_coordinates),getString(R.string.tracker_settings),getString(R.string.network_settings)},(d,index)->enqueueCommand(device,commands[index])));
    }

    private void enqueueCommand(String device,String text) {
        run(session -> {api.request("POST","/v1/devices/"+encode(device)+"/commands",session,new JSONObject().put("text",text));return () -> {Toast.makeText(this,getString(R.string.command_queued_the_result_will_appear_after_the_tracker),Toast.LENGTH_LONG).show();commands();};});
    }
    private void serverSettings() {
        LinearLayout form=column();EditText url=field(form,getString(R.string.app_server_address),false);url.setText(BackendClient.BASE_URL);
        label(form,getString(R.string.sign_in_sessions_are_stored_separately_for_each_server),14);
        AlertDialog dialog=new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.app_server)).setView(scroll(form)).setNegativeButton(getString(R.string.cancel),null).setPositiveButton(getString(R.string.save),null).create();
        dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{try {
            String normalized=BackendClient.normalizeServer(url.getText().toString());
            if(!normalized.equals(BackendClient.BASE_URL) || !getSharedPreferences("service",MODE_PRIVATE).contains("url")) {
                getSharedPreferences("service",MODE_PRIVATE).edit().putString("url",normalized).commit();
                BackendClient.BASE_URL=normalized;dialog.dismiss();recreate();
            }else dialog.dismiss();
        }catch(IllegalArgumentException e){url.setError(UiText.error(DashboardActivity.this, e));}}));showProtectedDialog(dialog);
    }
    private boolean googleConfigured() {
        try { Bundle metadata = getPackageManager().getApplicationInfo(getPackageName(),android.content.pm.PackageManager.GET_META_DATA).metaData; return metadata!=null && !metadata.getString("com.google.android.geo.API_KEY","").isBlank(); }
        catch(android.content.pm.PackageManager.NameNotFoundException error) { return false; }
    }
    private void providers() {
        boolean google = getSharedPreferences("map_settings",MODE_PRIVATE).getBoolean("google",false);
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.map_provider)).setSingleChoiceItems(new String[]{"OpenStreetMap", "Google Maps"},google?1:0,(dialog,index) -> {
            if(index==1 && !googleConfigured()) {
                dialog.dismiss(); showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.google_maps_is_not_available_yet)).setMessage(getString(R.string.google_maps_is_not_configured_for_this_app_yet)).setPositiveButton(getString(R.string.got_it),null)); return;
            }
            if(index==1 && com.google.android.gms.common.GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this)!=com.google.android.gms.common.ConnectionResult.SUCCESS) {
                dialog.dismiss(); showProtectedDialog(new MaterialAlertDialogBuilder(this).setMessage(getString(R.string.google_maps_requires_up_to_date_google_play_services)).setPositiveButton(getString(R.string.got_it),null)); return;
            }
            getSharedPreferences("map_settings",MODE_PRIVATE).edit().putBoolean("google",index==1).apply(); dialog.dismiss(); openMap();
        }).setNegativeButton(getString(R.string.close),null));
    }
    private void closeMap() {
        mapReady=false;
        if(map!=null) { if(map.getParent() instanceof android.view.ViewGroup parent)parent.removeView(map); map.destroy(); map=null; }
        if(googleMap!=null) { if(googleMap.view.getParent() instanceof android.view.ViewGroup parent)parent.removeView(googleMap.view); if(resumed)googleMap.pause(); if(started)googleMap.stop(); googleMap.destroy(); googleMap=null; }
    }
    private void openMap() {
        closeMap(); mapFrame.removeAllViews();
        boolean useGoogle=getSharedPreferences("map_settings",MODE_PRIVATE).getBoolean("google",false) && googleConfigured();
        if(useGoogle) {
            googleMap=new GoogleTrackerMap(this,() -> { mapReady=true; mapInsets(); draw(true); },this::parkingPin,this::mapDevice,tools::newPlace); mapFrame.addView(googleMap.view,new FrameLayout.LayoutParams(-1,-1));
            if(started)googleMap.start(); if(resumed)googleMap.resume();
        } else { map=new WebView(this); mapFrame.addView(map,new FrameLayout.LayoutParams(-1,-1)); configureMap(); }
    }
    private void mapInsets() {
        if(!mapReady || topOverlay==null)return;
        int left=landscape?compactHeader.getRight():0,top=landscape?dp(16):compactHeader.getHeight()+dp(32),bottom=dp(16);
        int controlsTop=landscape?dp(16):compactHeader.getBottom()+dp(16);
        if(mapControls!=null && mapControls.getLayoutParams() instanceof CoordinatorLayout.LayoutParams params && params.topMargin!=controlsTop) {
            params.topMargin=controlsTop; mapControls.setLayoutParams(params);
        }
        float density=getResources().getDisplayMetrics().density;
        int right = mapControls.getWidth() + dp(16);
        if(googleMap!=null)googleMap.padding(left,top,right,bottom);
        else if(map!=null)map.evaluateJavascript("setInsets("+(top/density)+","+(bottom/density)+","+(left/density)+","+(right/density)+")",null);
    }
    @SuppressLint("SetJavaScriptEnabled")
    private void configureMap() {
        mapReady = false;
        WebSettings settings = map.getSettings(); settings.setJavaScriptEnabled(true); settings.setAllowFileAccess(false); settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setUserAgentString(settings.getUserAgentString()+" SpurenleserAndroid/0.6 (+https://tracker.pmat.pp.ua)");
        CookieManager.getInstance().setAcceptThirdPartyCookies(map,false);
        map.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                android.net.Uri uri = request.getUrl();
                if ("tracker.pmat.pp.ua".equals(uri.getHost()) && uri.getPath() != null && uri.getPath().startsWith("/app-map/")) {
                    String name = uri.getLastPathSegment();
                    if (Arrays.asList("index.html","leaflet.js","leaflet.css").contains(name)) {
                        try { return new WebResourceResponse(name.endsWith("js") ? "application/javascript" : name.endsWith("css") ? "text/css" : "text/html", "UTF-8", getAssets().open("map/"+name)); }
                        catch (java.io.IOException error) { return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0])); }
                    }
                }
                if ("https".equals(uri.getScheme()) && "tile.openstreetmap.org".equals(uri.getHost())) return null;
                return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                android.net.Uri uri = request.getUrl();
                if (view == map && request.isForMainFrame() && "spurenleser".equals(uri.getScheme())) {
                    try {
                        if ("stop".equals(uri.getHost())) parkingPin(Integer.parseInt(uri.getLastPathSegment()));
                        if ("device".equals(uri.getHost())) mapDevice(uri.getLastPathSegment());
                        if ("place".equals(uri.getHost())) tools.newPlace(Double.parseDouble(uri.getQueryParameter("lat")), Double.parseDouble(uri.getQueryParameter("lon")));
                    } catch (IllegalArgumentException | NullPointerException ignored) { }
                    return true;
                }
                if ("https".equals(request.getUrl().getScheme()) && "www.openstreetmap.org".equals(request.getUrl().getHost())) startActivity(new Intent(Intent.ACTION_VIEW,request.getUrl()));
                return true;
            }
            @Override public void onPageFinished(WebView view,String url) { if (view == map) { mapReady = true; UiText.localizeMap(view); mapInsets(); draw(true); } }
        });
        map.loadUrl("https://tracker.pmat.pp.ua/app-map/index.html");
    }
    void updatedPlaces(JSONArray rows) {
        places = rows;
        draw(false);
    }
    void invitedDevice(String id) {
        selectDevice(id);
        navigation.setSelectedItemId(R.id.nav_map);
        loadDevices(true);
    }
    private void mapDevice(String id) {
        if (devices.stream().noneMatch(device -> id.equals(device.optString("id")))) return;
        if (selected.equals(id)) { openTracker(); return; }
        selectDevice(id);
        showPage(currentPage);
        focusTracker();
    }
    private void draw(boolean fit) {
        if (!mapReady) return;
        JSONArray markers = new JSONArray();
        for (JSONObject device : devices) {
            JSONObject event = positions.get(device.optString("id"));
            if (event == null) continue;
            try {
                JSONObject data = event.getJSONObject("data");
                JSONObject marker = new JSONObject().put("id",device.getString("id")).put("name",name(device)).put("lat",data.getDouble("latitude")).put("lon",data.getDouble("longitude"));
                PositionTrail trail = trails.get(device.getString("id"));
                if (currentPage != R.id.nav_history && trail != null && trail.from() != null) {
                    marker.put("fromLat",trail.from().getDouble("latitude")).put("fromLon",trail.from().getDouble("longitude"));
                }
                markers.put(marker);
            } catch (JSONException ignored) { }
        }
        JSONArray visibleRoute=currentPage==R.id.nav_history?route:new JSONArray();
        int cursor=visibleRoute.length()>0?routeSeek.getProgress():-1;
        JSONArray visibleStops=new JSONArray();
        if(currentPage==R.id.nav_history)for(RouteStops.Spot spot:stops) {
            RouteStops.Stop stop = spot.first();
            try { visibleStops.put(new JSONObject().put("lat",stop.latitude()).put("lon",stop.longitude()).put("index",stop.index()).put("label",spotText(spot))); } catch (JSONException ignored) { }
        }
        if (googleMap!=null) { googleMap.render(markers,selected,visibleRoute,visibleStops,places,fit,cursor); return; }
        map.evaluateJavascript("render("+markers+","+JSONObject.quote(selected)+","+visibleRoute+","+fit+","+cursor+","+visibleStops+","+places+")",null);
    }
    private String name(JSONObject device) { return device.optString("name", "").isBlank() ? device.optString("id") : device.optString("name"); }
    interface Work { Runnable execute(String session) throws Exception; }
    void run(Work work) {
        run(work,error -> setStatus(error instanceof BackendClient.Failure failure && failure.code.equals("claim_unavailable")
                ? getString(R.string.check_the_code_tracker_not_found_or_already_belongs)
                : getString(R.string.could_not_load_data_check_your_internet_connection_and)));
    }
    void run(Work work, Consumer<Exception> onError) {
        if (token.isEmpty()) return;
        if (loading) {
            Toast.makeText(this, R.string.request_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        loading = true; int requestGeneration = generation; String session = token;
        worker.execute(() -> {
            try {
                Runnable result = work.execute(session);
                runOnUiThread(() -> { if (!closed && generation == requestGeneration) { loading = false; result.run(); } });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (closed || generation != requestGeneration) return;
                    loading = false;
                    if (error instanceof BackendClient.Failure failure && failure.status == 401) {
                        new KeyStore(this,"spurenleser-account-v1","account_session").remove(BackendClient.BASE_URL); login();
                        Toast.makeText(this,getString(R.string.session_expired_sign_in_again),Toast.LENGTH_LONG).show();
                    } else onError.accept(error);
                });
            }
        });
    }
    private String encode(String text) { return android.net.Uri.encode(text); }
    private void loadDevices(boolean fit) {
        run(session -> {
            List<JSONObject> fetched = new ArrayList<>(); Map<String,JSONObject> points = new HashMap<>(); Map<String,JSONObject> power = new HashMap<>(); String after = "";
            do {
                JSONObject page = api.request("GET","/v1/devices?after="+encode(after),session,null);
                JSONArray rows = page.getJSONArray("devices");
                for (int i=0;i<rows.length();i++) fetched.add(rows.getJSONObject(i));
                after = page.optString("next_cursor", "");
            } while (!after.isEmpty() && !closed && !Thread.currentThread().isInterrupted());
            JSONArray savedPlaces = null;
            if (fit) {
                try { savedPlaces = api.request("GET","/v1/places",session,null).getJSONArray("places"); }
                catch (BackendClient.Failure failure) { if (failure.status == 401) throw failure; }
                catch (java.io.IOException ignored) { }
            }
            JSONArray loadedPlaces = savedPlaces;
            for (JSONObject device : fetched) {
                if (closed || Thread.currentThread().isInterrupted()) return () -> { };
                try { points.put(device.getString("id"),api.request("GET","/v1/devices/"+device.getString("id")+"/position",session,null)); }
                catch (BackendClient.Failure failure) { if (failure.status != 404) throw failure; }
                try { power.put(device.getString("id"),api.request("GET","/v1/devices/"+device.getString("id")+"/battery",session,null)); }
                catch (BackendClient.Failure failure) { if (failure.status != 404) throw failure; }
            }
            return () -> {
                if (loadedPlaces != null) places = loadedPlaces;
                trails.keySet().retainAll(points.keySet());
                points.replaceAll((id, event) -> trails.computeIfAbsent(id, key -> new PositionTrail()).update(event));
                devices.clear(); devices.addAll(fetched); positions.clear(); positions.putAll(points); batteries.clear(); batteries.putAll(power);
                if (devices.stream().noneMatch(d -> d.optString("id").equals(selected))) selectDevice(devices.isEmpty() ? "" : devices.get(0).optString("id"));
                syncSummary=devices.isEmpty() ? getString(R.string.no_trackers_yet_add_your_first_via_bluetooth) : "";
                setStatus(syncSummary);
                selection(); if (currentPage==R.id.nav_history && !routeSummary.isEmpty()) setStatus(routeSummary); if(currentPage==R.id.nav_devices)renderDevices(); draw(fit);
                if(restoreTracker && !selected.isEmpty()) {restoreTracker=false;openTracker();}
                if(restoreRoute && !selected.isEmpty()) loadRoute(restoredEvent);
            };
        });
    }
    private void selectDevice(String id) {
        if(selected.equals(id))return;
        selected=id;
        clearRoute();
        restoreRoute=false;
        restoredEvent="";
    }
    private void clearRoute() {
        routeVersion++;
        pauseRoute();
        route=new JSONArray();
        routeIds=List.of();
        stops=new ArrayList<>();
        routeSummary="";
        if(routeTools!=null)routeTools.setVisibility(View.GONE);
    }
    private void selection() {
        routeTools.setVisibility(currentPage==R.id.nav_history && route.length()>0 ? View.VISIBLE : View.GONE);
        routeButton.setEnabled(!selected.isEmpty()); historyDay.setEnabled(!selected.isEmpty()); select.setEnabled(!devices.isEmpty());
        JSONObject device = devices.stream().filter(d -> d.optString("id").equals(selected)).findFirst().orElse(null);
        select.setText(device == null ? getString(R.string.no_trackers) : name(device)+" ›");
        emptyAdd.setVisibility(device==null?View.VISIBLE:View.GONE); deviceActions.setVisibility(device==null?View.GONE:View.VISIBLE);
        JSONObject point = positions.get(selected), battery=batteries.get(selected);
        detail.setText(device==null?getString(R.string.add_a_device_to_see_it_on_the_map):"viewer".equals(device.optString("access")) ? getString(R.string.viewer_access) : device.optString("protocol", device.optString("sim_phone","")));
        detail.setVisibility(detail.getText().length()==0 ? View.GONE : View.VISIBLE);
        nativeActions.setVisibility(device != null && device.has("protocol") ? View.GONE : View.VISIBLE);
        ownerActions.setVisibility(device==null || "viewer".equals(device.optString("access")) ? View.GONE : View.VISIBLE);
        powerIcon(compactPower,battery);
        JSONObject data=battery==null?null:battery.optJSONObject("data");
        String mode=data==null?"":data.optString("tracking_mode");
        String connectivity=device==null?"":device.optString("connectivity");
        if(!"online".equals(connectivity))mode="";
        boolean moving = "moving".equals(mode);
        boolean stationary = "stationary".equals(mode);
        compactMotion.setVisibility(moving || stationary ? View.VISIBLE : View.GONE);
        if (moving || stationary) {
            badge(compactMotion, moving ? R.drawable.ic_motion : R.drawable.ic_stationary, "",
                    getString(moving ? R.string.moving : R.string.stationary));
        }

        String received=device==null?"":device.optString("last_seen_at", "");
        if(received.isEmpty())received=latestReceived(point,battery);
        String receivedAge=received.isEmpty()?"—":timestampAge(received);
        badge(compactContact,R.drawable.ic_refresh,receivedAge,getString(R.string.last_contact)+receivedAge);
        badge(telemetry,R.drawable.ic_refresh,(connectivity.equals("offline")?getString(R.string.offline):connectivity.equals("online")?getString(R.string.online):getString(R.string.unknown_connectivity))+" · "+receivedAge,getString(R.string.last_contact)+receivedAge);
    }
    private void badge(TextView view,int icon,String text,String description) {
        android.graphics.drawable.Drawable drawable=androidx.appcompat.content.res.AppCompatResources.getDrawable(this,icon).mutate();
        drawable.setTint(tone(com.google.android.material.R.attr.colorOnSurfaceVariant)); drawable.setBounds(0,0,dp(20),dp(20));
        view.setCompoundDrawablesRelative(drawable,null,null,null); view.setCompoundDrawablePadding(dp(6));
        view.setText(text); view.setContentDescription(description); view.setTooltipText(description);
    }
    private String positionAge(JSONObject event) { return timestampAge(event.optString("recorded_at")); }
    private String timestampAge(String timestamp) {
        try {
            long seconds=Duration.between(Instant.parse(timestamp),Instant.now()).getSeconds();
            return seconds<0?getString(R.string.check_the_time):seconds<60?getString(R.string.time_1_min_ago):seconds<3600?seconds/60+getString(R.string.min_ago_detail):seconds<86400?seconds/3600+getString(R.string.h_ago):seconds/86400+getString(R.string.d_ago);
        } catch(Exception ignored) {return getString(R.string.unknown_time);}
    }
    private String latestReceived(JSONObject first,JSONObject second) {
        String a=first==null?"":first.optString("received_at"),b=second==null?"":second.optString("received_at");
        try { return a.isEmpty()?b:b.isEmpty()?a:Instant.parse(a).isAfter(Instant.parse(b))?a:b; }catch(Exception ignored){return "";}
    }
    void powerIcon(TextView view, JSONObject event) {
        JSONObject data = event == null ? null : event.optJSONObject("data");
        boolean external = data != null && ("external".equals(data.optString("power_source")) || data.optBoolean("external_power"));
        int level = data == null ? -1 : data.optInt("battery_percent", -1);
        boolean known = level >= 0 && level <= 100;
        int icon = external ? R.drawable.ic_power_plug : known ? R.drawable.ic_battery : R.drawable.ic_mode_unknown;
        int description = external ? R.string.external_power : !known ? R.string.battery_level_unknown_detail
                : level <= 20 ? R.string.charge_low : level < 70 ? R.string.charge_medium : R.string.charge_high;
        android.graphics.drawable.Drawable drawable = androidx.appcompat.content.res.AppCompatResources.getDrawable(this,icon).mutate();
        if (icon == R.drawable.ic_battery) drawable.setLevel(level * 100);
        drawable.setTint(tone(icon == R.drawable.ic_battery && level <= 20
                ? androidx.appcompat.R.attr.colorError : com.google.android.material.R.attr.colorOnSurfaceVariant));
        drawable.setBounds(0,0,dp(24),dp(24));
        view.setCompoundDrawablesRelative(drawable,null,null,null);
        view.setContentDescription(getString(description));
        view.setTooltipText(getString(description));
    }
    private String stopText(RouteStops.Stop stop) {
        Duration duration=stop.duration();
        return (stop.from().isEmpty()?getString(R.string.before_period):shortTime(stop.from()))+" – "+shortTime(stop.to())
                +(duration==null?"":" ("+RouteStops.duration(duration,getString(R.string.hours_short),getString(R.string.minutes_short))+")");
    }
    private void toggleRoute() {
        if (playing) { pauseRoute(); return; }
        if (route.length() < 2) return;
        if (routeSeek.getProgress() == routeSeek.getMax()) routePoint(0);
        playing = true;
        playButton.setText(R.string.pause_route);
        timer.postDelayed(advance, 800);
    }
    private void pauseRoute() {
        playing = false;
        timer.removeCallbacks(advance);
        if (playButton != null) playButton.setText(R.string.play_route);
    }
    private String spotText(RouteStops.Spot spot) {
        if (spot.visits().size() == 1) return stopText(spot.first());
        String total = spot.total() == null ? "" : " · " + RouteStops.duration(spot.total(),getString(R.string.hours_short),getString(R.string.minutes_short));
        return shortTime(spot.first().to()) + " · " + getString(R.string.visit_count, spot.visits().size()) + total;
    }
    private void chooseStop() {
        pauseRoute();
        String[] items = stops.stream().map(this::spotText).toArray(String[]::new);
        showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(R.string.stops).setItems(items,
                (dialog,index) -> parkingPin(stops.get(index).first().index())).setNegativeButton(R.string.close,null));
    }
    private void parkingPin(int index) {
        if (currentPage != R.id.nav_history) return;
        pauseRoute();
        for (RouteStops.Spot spot : stops) {
            if (spot.first().index() != index) continue;
            if (spot.visits().size() == 1) routePoint(index);
            else showProtectedDialog(new MaterialAlertDialogBuilder(this).setTitle(spotText(spot))
                    .setItems(spot.visits().stream().map(this::stopText).toArray(String[]::new),
                            (dialog,which) -> routePoint(spot.visits().get(which).index())).setNegativeButton(R.string.close,null));
            return;
        }
    }
    private void routePoint(int index) {
        routeSeek.setProgress(index);
        if(mapReady) { if(googleMap!=null)googleMap.point(index); else map.evaluateJavascript("routePoint("+index+")",null); }
    }
    private String shortTime(String value) {
        return DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(getResources().getConfiguration().getLocales().get(0)).withZone(ZoneId.systemDefault()).format(Instant.parse(value));
    }
    private String time(String value) {
        try { return DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM).withLocale(getResources().getConfiguration().getLocales().get(0)).withZone(ZoneId.systemDefault()).format(Instant.parse(value)); }
        catch (Exception error) { return getString(R.string.unknown_time_detail); }
    }
    private void chooseDevice() {
        LinearLayout layout = column(); EditText search = new EditText(this); search.setHint(getString(R.string.find_by_name_or_id)); search.setSingleLine(true); layout.addView(search);
        ListView list = new ListView(this); layout.addView(list,new LinearLayout.LayoutParams(-1,dp(300)));
        List<JSONObject> visible = new ArrayList<>(devices); ArrayAdapter<String> adapter = new ArrayAdapter<>(this,android.R.layout.simple_list_item_1); list.setAdapter(adapter);
        Runnable update = () -> {
            visible.clear(); adapter.clear(); String query = search.getText().toString().toLowerCase(Locale.ROOT);
            for (JSONObject d : devices) if ((name(d)+d.optString("id")).toLowerCase(Locale.ROOT).contains(query)) {
                visible.add(d); JSONObject point = positions.get(d.optString("id"));
                adapter.add(name(d)+" · "+(point == null ? getString(R.string.no_coordinates) : time(point.optString("recorded_at"))));
            }
        }; update.run();
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            public void onTextChanged(CharSequence s,int start,int before,int count) { update.run(); }
            public void afterTextChanged(android.text.Editable s) { }
        });
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.choose_a_tracker)).setView(layout).setNegativeButton(getString(R.string.close),null).create();
        list.setOnItemClickListener((parent,view,index,id) -> { selectDevice(visible.get(index).optString("id")); showPage(currentPage); if (mapReady) { if(googleMap!=null)googleMap.focus(selected); else map.evaluateJavascript("focusDevice("+JSONObject.quote(selected)+")",null); } dialog.dismiss(); }); showProtectedDialog(dialog);
    }
    EditText field(LinearLayout parent,String text,boolean secret) {
        TextView caption = label(parent,text,14); EditText view = new EditText(this); view.setId(View.generateViewId()); caption.setLabelFor(view.getId()); view.setSingleLine(true); view.setSaveEnabled(false); view.setMinHeight(dp(48));
        view.setInputType(InputType.TYPE_CLASS_TEXT | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0)); parent.addView(view); return view;
    }
    ScrollView scroll(View content) { ScrollView scroll = new ScrollView(this); scroll.addView(content); return scroll; }
    private void claim() { startActivityForResult(new Intent(this,AddDeviceActivity.class),42); }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==42 && result==RESULT_OK && data!=null) {selectDevice(data.getStringExtra("device_id"));loadDevices(true);}
    }
    private void recentRoute(int days) {
        if(selected.isEmpty())return;
        if(loading) {Toast.makeText(this,getString(R.string.wait_for_data_to_load),Toast.LENGTH_SHORT).show();return;}
        to=Instant.now(); from=to.minus(Duration.ofDays(days));
        loadRoute();
    }
    private void dayRoute(int daysAgo) {
        if(selected.isEmpty())return;
        if(loading) {Toast.makeText(this,getString(R.string.wait_for_data_to_load),Toast.LENGTH_SHORT).show();return;}
        from=LocalDate.now().minusDays(daysAgo).atStartOfDay(ZoneId.systemDefault()).toInstant();
        to=daysAgo==0?Instant.now():LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant();
        loadRoute();
    }
    private void period() {
        Instant[] draft = {from, to};
        LinearLayout form = column();
        label(form,getString(R.string.period)+ZoneId.systemDefault()+getString(R.string.up_to_31_days_the_end_time_is_excluded),14);
        Button start = button(form,getString(R.string.from)+time(draft[0].toString()),() -> { });
        Button end = button(form,getString(R.string.to)+time(draft[1].toString()),() -> { });
        start.setOnClickListener(v -> pickTime(draft[0],value -> { draft[0]=value; start.setText(getString(R.string.from)+time(value.toString())); }));
        end.setOnClickListener(v -> pickTime(draft[1],value -> { draft[1]=value; end.setText(getString(R.string.to)+time(value.toString())); }));
        int[] days = {1, 2, 7};
        int[] labels = {R.string.last_24_hours, R.string.last_two_days, R.string.last_week};
        for(int index=0;index<days.length;index++) {
            int count=days[index];
            button(form,getString(labels[index]),() -> {
                draft[1]=Instant.now(); draft[0]=draft[1].minus(Duration.ofDays(count));
                start.setText(getString(R.string.from)+time(draft[0].toString()));
                end.setText(getString(R.string.to)+time(draft[1].toString()));
            });
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.selected_tracker_route)).setView(scroll(form)).setNegativeButton(getString(R.string.close),null).setNeutralButton(getString(R.string.clear),(d,w) -> { clearRoute(); showPage(currentPage); }).setPositiveButton(getString(R.string.show),null).create();
        dialog.setOnShowListener(v -> dialog.getButton(-1).setOnClickListener(button -> {
            if (!draft[1].isAfter(draft[0]) || Duration.between(draft[0],draft[1]).compareTo(Duration.ofDays(31))>0) { Toast.makeText(this,getString(R.string.choose_a_period_from_start_to_end_no_longer),Toast.LENGTH_LONG).show(); return; }
            if (loading) { Toast.makeText(this,getString(R.string.wait_for_data_to_load),Toast.LENGTH_SHORT).show(); return; }
            from=draft[0]; to=draft[1]; dialog.dismiss(); loadRoute();
        })); showProtectedDialog(dialog);
    }
    private void pickTime(Instant initial,java.util.function.Consumer<Instant> result) {
        ZonedDateTime date = initial.atZone(ZoneId.systemDefault());
        showProtectedDialog(new DatePickerDialog(this,(view,y,m,d) -> showProtectedDialog(new TimePickerDialog(this,(clock,h,min) -> result.accept(LocalDateTime.of(y,m+1,d,h,min).atZone(ZoneId.systemDefault()).toInstant()),date.getHour(),date.getMinute(),true)),date.getYear(),date.getMonthValue()-1,date.getDayOfMonth()));
    }
    private void loadRoute() {
        loadRoute("");
    }
    private void loadRoute(String resumeEvent) {
        if (loading) {
            Toast.makeText(this, R.string.request_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        String device = selected; Instant rangeStart = from, rangeEnd = to;
        restoredEvent = resumeEvent;
        restoreRoute = false;
        clearRoute(); int version = routeVersion; setStatus(getString(R.string.loading_route)); draw(false);
        run(session -> {
            JSONArray points = new JSONArray(), legacy = new JSONArray(), parking = null;
            List<String> ids = new ArrayList<>();
            Map<String,Integer> indices = new HashMap<>();
            String cursor = "";
            String path = "/v1/devices/"+device+"/history?from="+encode(rangeStart.toString())+"&to="+encode(rangeEnd.toString())+"&limit=100";
            do {
                JSONObject page = api.request("GET",path+(cursor.isEmpty() ? "&parking=1" : "&cursor="+encode(cursor)),session,null);
                if (cursor.isEmpty()) parking = page.optJSONArray("parking");
                JSONArray events = page.getJSONArray("events");
                for (int i=0;i<events.length();i++) {
                    JSONObject event=events.getJSONObject(i), data=event.getJSONObject("data");
                    ids.add(event.getString("event_id"));
                    if (parking == null) legacy.put(event);
                    else indices.put(event.getString("event_id"), points.length());
                    points.put(new JSONArray().put(data.getDouble("latitude")).put(data.getDouble("longitude")).put(event.getString("recorded_at")));
                }
                cursor = page.optString("next_cursor","");
            } while (!cursor.isEmpty() && points.length()<10000 && routeVersion==version && !closed && !Thread.currentThread().isInterrupted());
            boolean truncated = !cursor.isEmpty();
            List<RouteStops.Spot> found = RouteStops.resolve(parking,indices,legacy);
            int point = resumeEvent.isEmpty() ? 0 : Math.max(0, ids.indexOf(resumeEvent));
            return () -> {
                if (!selected.equals(device) || routeVersion != version) return;
                showRoute(points, ids, found, point, truncated);
            };
        });
    }

    private void showRoute(JSONArray points, List<String> ids, List<RouteStops.Spot> found, int point, boolean truncated) {
        int version = routeVersion;
        restoredEvent = "";
        routeIds = ids;
        route = points;
        stops = found;
        playButton.setEnabled(points.length()>1);
        stopsButton.setText(getString(R.string.stops)+" ("+found.size()+")");
        stopsButton.setVisibility(found.isEmpty()?View.GONE:View.VISIBLE);
        routeSeek.setMax(Math.max(0,points.length()-1));
        routeSeek.setProgress(point);
        if (points.length()>0) badge(routeTime,R.drawable.ic_point_time,shortTime(points.optJSONArray(point).optString(2)),getString(R.string.route_point_time_and_number));
        routeSummary = time(from.toString())+" — "+time(to.toString())+"\n"+(points.length()==0 ? getString(R.string.no_points_in_the_selected_period) : getString(R.string.stops)+": "+found.size()+(truncated ? getString(R.string.showing_the_first_10_000_shorten_the_period) : ""));
        if(currentPage==R.id.nav_history)setStatus(routeSummary);
        selection();
        androidx.core.view.OneShotPreDrawListener.add(compactHeader, () -> {
            if (version != routeVersion || closed) return;
            mapInsets();
            draw(true);
        });
    }

    private void profile() {
        timer.removeCallbacks(refresh);
        ScrollView scroll = new ScrollView(this); LinearLayout form = column(); form.setPadding(dp(16),0,dp(16),dp(16)); scroll.addView(form);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setView(scroll).setNegativeButton(getString(R.string.close),null).create();
        AccountPanel panel = new AccountPanel(this,form,true,value -> { if (!token.equals(value)) { token=value; generation++; loading=false; startRealtime(); } },() -> { dialog.dismiss(); login(); });
        profilePanel = panel; dialog.setOnDismissListener(d -> { panel.close(); profilePanel = null; if (!token.isEmpty() && resumed) timer.postDelayed(refresh,30000); }); showProtectedDialog(dialog);
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("destination",currentPage); state.putString("selected_device",selected);
        state.putLong("history_from",from.toEpochMilli()); state.putLong("history_to",to.toEpochMilli());
        int point = routeSeek == null ? 0 : routeSeek.getProgress();
        state.putString("history_event", point < routeIds.size() ? routeIds.get(point) : restoredEvent);
        state.putBoolean("restore_route",restoreRoute || !restoredEvent.isEmpty() || route.length()>0);
        state.putBoolean("tracker_open",trackerOverlay!=null);
        super.onSaveInstanceState(state);
    }
    @Override public void onBackPressed() { if(trackerOverlay!=null) {closeTracker();return;} if (account!=null && account.back())return; if(!token.isEmpty() && navigation!=null) { if(currentPage!=R.id.nav_map) {navigation.setSelectedItemId(R.id.nav_map);return;} } super.onBackPressed(); }
    @Override protected void onStart() { super.onStart(); started=true; if(googleMap!=null)googleMap.start(); }
    @Override protected void onStop() { if(googleMap!=null)googleMap.stop(); started=false; super.onStop(); }
    @Override public void onLowMemory() { super.onLowMemory(); if(googleMap!=null)googleMap.lowMemory(); }
    @Override protected void onResume() { super.onResume(); resumed=true; startRealtime(); if (!token.isEmpty()) { if (!hasSession(this)) login(); else { timer.removeCallbacks(refresh); timer.postDelayed(refresh,30000); } } if(map!=null)map.onResume(); if(googleMap!=null)googleMap.resume(); }
    @Override protected void onPause() { pauseRoute(); stopRealtime(); if(googleMap!=null)googleMap.pause(); resumed=false; timer.removeCallbacks(refresh); if(map!=null)map.onPause(); super.onPause(); }
    @Override protected void onDestroy() { stopRealtime(); closed=true; closeTracker(); generation++; timer.removeCallbacks(refresh); if(account!=null)account.close(); if(profilePanel!=null)profilePanel.close(); closeMap(); worker.shutdownNow(); super.onDestroy(); }
}
