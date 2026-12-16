package pl.pasha.spurenleser;

import android.app.Activity;
import android.os.CancellationSignal;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textfield.TextInputEditText;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.ClearCredentialException;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import org.json.JSONObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AccountPanel {
    private final Activity activity;
    private final LinearLayout parent;
    private final BackendClient api = new BackendClient();
    private final String server=BackendClient.BASE_URL;
    private final KeyStore store;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final CancellationSignal cancellation = new CancellationSignal();
    private final List<Button> buttons = new ArrayList<>();
    private final TextView status;
    private final EditText email, password, newPassword;
    private final Button changePassword, logout;
    private final java.util.function.Consumer<String> signedIn;
    private final Runnable signedOut;
    private boolean registering;
    private final boolean profile;
    private volatile String token = "";
    private boolean waitingGoogle;
    private volatile boolean closed;

    AccountPanel(Activity activity, LinearLayout parent, boolean profile, java.util.function.Consumer<String> signedIn, Runnable signedOut) {
        this.profile = profile; this.signedIn = signedIn; this.signedOut = signedOut;
        this.activity = activity; this.parent = parent;
        store = new KeyStore(activity, "spurenleser-account-v1", "account_session");
        TextView title = label(profile ? activity.getString(R.string.profile) : activity.getString(R.string.welcome)); title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
        label(profile ? activity.getString(R.string.manage_your_spurenleser_account) : activity.getString(R.string.sign_in_to_see_your_trackers_and_routes));
        status = label(activity.getString(R.string.not_signed_in));
        Button googleButton = button(activity.getString(R.string.sign_in_with_google), this::google);
        googleButton.setVisibility(profile ? View.GONE : View.VISIBLE);
        email = field(activity.getString(R.string.email), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        password = field(profile ? activity.getString(R.string.current_password) : activity.getString(R.string.password), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Button login = button(activity.getString(R.string.sign_in), () -> {
            String address = email.getText().toString().trim(); String secret = password.getText().toString();
            password.setText("");
            run(() -> {
                JSONObject credentials = new JSONObject().put("email", address).put("password", secret);
                if (registering) api.request("POST", "/v1/auth/register", "", credentials);
                accept(api.request("POST", "/v1/auth/login", "", credentials));
            });
        });
        login.setVisibility(profile ? View.GONE : View.VISIBLE);
        Button register = button(activity.getString(R.string.create_account), () -> {
            registering = !registering;
            title.setText(registering ? activity.getString(R.string.create_account) : activity.getString(R.string.welcome));
            login.setText(registering ? activity.getString(R.string.create_account_and_sign_in) : activity.getString(R.string.sign_in));
            password.setText("");
            status.setText(registering ? activity.getString(R.string.password_12_72_bytes_google_sign_in_needs_no) : activity.getString(R.string.not_signed_in));
            for (Button b : buttons) if (b.getTag() != null && b.getTag().equals("registration")) b.setText(registering ? activity.getString(R.string.already_have_an_account_sign_in) : activity.getString(R.string.create_account));
        });
        register.setTextColor(Design.primary(activity));register.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Design.color(activity,com.google.android.material.R.attr.colorSurfaceContainerLow)));
        register.setTag("registration"); register.setVisibility(profile ? View.GONE : View.VISIBLE);
        email.setVisibility(profile ? View.GONE : View.VISIBLE);
        ((View) email.getTag()).setVisibility(profile ? View.GONE : View.VISIBLE);
        newPassword = field(activity.getString(R.string.new_password_at_least_12_characters), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        changePassword = button(activity.getString(R.string.change_password), () -> {
            String old = password.getText().toString(); String next = newPassword.getText().toString();
            password.setText(""); newPassword.setText("");
            run(() -> accept(api.request("POST", "/v1/auth/password", token, new JSONObject().put("current_password", old).put("new_password", next))));
        });
        TextView passwordHelp = label(activity.getString(R.string.within_10_minutes_of_google_sign_in_you_can));
        newPassword.setVisibility(profile ? View.VISIBLE : View.GONE);
        ((View) newPassword.getTag()).setVisibility(profile ? View.VISIBLE : View.GONE);
        passwordHelp.setVisibility(profile ? View.VISIBLE : View.GONE);
        logout = button(activity.getString(R.string.sign_out), () -> {
            String revokedToken = token;
            store.remove(server); token = "";
            CredentialManager.create(activity).clearCredentialStateAsync(new ClearCredentialStateRequest(), new CancellationSignal(),
                activity::runOnUiThread, new CredentialManagerCallback<Void, ClearCredentialException>() {
                    @Override public void onResult(Void result) { }
                    @Override public void onError(ClearCredentialException error) { }
                });
            signedOut.run();
            ExecutorService revoke = Executors.newSingleThreadExecutor();
            revoke.execute(() -> {
                try { api.request("POST", "/v1/auth/logout", revokedToken, new JSONObject()); }
                catch (Exception error) {
                    if (!(error instanceof BackendClient.Failure failure && failure.status == 401)) activity.runOnUiThread(() -> {
                        if (!activity.isDestroyed()) android.widget.Toast.makeText(activity,activity.getString(R.string.signed_out_on_this_device_the_server_did_not),android.widget.Toast.LENGTH_LONG).show();
                    });
                } finally { revoke.shutdown(); }
            });
        });
        update();
        run(() -> {
            String saved = store.load(server);
            if (saved == null) return;
            JSONObject session = new JSONObject(saved);
            if (!Instant.parse(session.getString("expires_at")).isAfter(Instant.now())) {
                store.remove(server); return;
            }
            token = session.getString("access_token");
            try { if (!profile) api.request("GET", "/v1/devices", token, null); }
            catch (BackendClient.Failure e) {
                if (e.status == 401) { token = ""; store.remove(server); }
                throw e;
            }
            activity.runOnUiThread(() -> { if (!closed) { status.setText(activity.getString(R.string.signed_in)); signedIn.accept(token); } });
        });
    }
    private void google() {
        run(() -> {
            JSONObject challenge = api.request("POST", "/v1/auth/google/challenge", "", new JSONObject());
            String nonce = challenge.getString("nonce");
            GetCredentialRequest request = new GetCredentialRequest.Builder().addCredentialOption(
                new GetSignInWithGoogleOption.Builder(challenge.getString("client_id")).setNonce(nonce).build()).build();
            activity.runOnUiThread(() -> {
                if (closed) return;
                waitingGoogle = true; busy(true);
                CredentialManager.create(activity).getCredentialAsync(activity, request, cancellation,
                    activity::runOnUiThread, new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override public void onResult(GetCredentialResponse result) {
                            if (closed) return;
                            waitingGoogle = false;
                            try {
                                if (!(result.getCredential() instanceof CustomCredential credential)) throw new IllegalStateException();
                                String idToken = GoogleIdTokenCredential.createFrom(credential.getData()).getIdToken();
                                run(() -> accept(api.request("POST", "/v1/auth/google", "", new JSONObject().put("nonce", nonce).put("id_token", idToken))));
                            } catch (Exception e) { status.setText(activity.getString(R.string.could_not_read_the_google_response)); busy(false); }
                        }
                        @Override public void onError(GetCredentialException error) {
                            waitingGoogle = false;
                            if (!closed) { status.setText(activity.getString(R.string.google_sign_in_was_not_completed_try_again)); busy(false); }
                        }
                    });
            });
        });
    }
    private void accept(JSONObject session) throws Exception {
        store.save(server, session.toString());
        token = session.getString("access_token");
        activity.runOnUiThread(() -> { if (!closed) { status.setText(activity.getString(R.string.signed_in)); signedIn.accept(token); } });
    }
    private interface Work { void execute() throws Exception; }
    private void run(Work work) {
        busy(true);
        worker.execute(() -> {
            try { work.execute(); }
            catch (Exception error) {
                activity.runOnUiThread(() -> { if (!closed) status.setText(message(error)); });
            } finally { activity.runOnUiThread(() -> { if (!closed) busy(waitingGoogle); }); }
        });
    }
    private String message(Exception error) {
        if (error instanceof BackendClient.Failure failure) return switch (failure.code) {
            case "google_login_not_configured" -> activity.getString(R.string.google_sign_in_is_not_configured_on_the_server);
            case "account_exists" -> activity.getString(R.string.this_email_is_already_registered_sign_in_to_your);
            case "invalid_credentials" -> activity.getString(R.string.incorrect_email_or_password);
            case "invalid_password_format", "invalid_credentials_format" -> activity.getString(R.string.check_your_email_the_password_must_be_at_least);
            case "password_or_recent_google_login_required" -> activity.getString(R.string.enter_your_current_password_or_sign_in_with_google);
            case "rate_limited" -> activity.getString(R.string.too_many_attempts_wait_a_few_minutes);
            case "email_ownership_verification_required" -> activity.getString(R.string.linking_this_email_requires_separate_ownership_verification);
            default -> failure.status == 401 ? activity.getString(R.string.session_expired_sign_in_again) : activity.getString(R.string.server_temporarily_unavailable_try_again_later);
        };
        return activity.getString(R.string.could_not_connect_or_save_your_session_check_your);
    }
    private TextView label(String text) { TextView view = new TextView(activity); view.setText(text); view.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge); view.setTextColor(Design.onSurface(activity)); view.setPadding(0,dp(8),0,dp(8)); parent.addView(view); return view; }
    private EditText field(String caption, int type) {
        TextInputLayout input = new TextInputLayout(activity); input.setHint(caption); input.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        TextInputEditText view = new TextInputEditText(input.getContext()); view.setId(View.generateViewId()); view.setTag(input); view.setMinHeight(dp(56)); view.setInputType(type); view.setSingleLine(true); view.setSaveEnabled(false);
        input.addView(view,new LinearLayout.LayoutParams(-1,-2)); LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1,-2); layout.setMargins(0,dp(8),0,dp(8)); parent.addView(input,layout); return view;
    }
    private Button button(String text, Runnable action) {
        Button view = new MaterialButton(activity); view.setText(text); view.setMinHeight(dp(48)); view.setAllCaps(false); view.setOnClickListener(v -> action.run()); LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1,-2); layout.setMargins(0,dp(4),0,dp(4)); parent.addView(view,layout); buttons.add(view); return view;
    }
    private void busy(boolean busy) { for (Button button : buttons) button.setEnabled(!busy); if (!busy) update(); }
    private void update() { if (changePassword != null) changePassword.setVisibility(!profile || token.isEmpty() ? View.GONE : View.VISIBLE); if (logout != null) logout.setVisibility(!profile || token.isEmpty() ? View.GONE : View.VISIBLE); }
    private int dp(int value) { return (int)(value * activity.getResources().getDisplayMetrics().density); }
    boolean back() {
        if (!registering) return false;
        for (Button button : buttons) if ("registration".equals(button.getTag())) { button.performClick(); return true; }
        return false;
    }
    void close() { closed = true; cancellation.cancel(); worker.shutdownNow(); }
}
