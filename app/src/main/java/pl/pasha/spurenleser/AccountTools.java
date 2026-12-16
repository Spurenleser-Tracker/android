package pl.pasha.spurenleser;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.Uri;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;

final class AccountTools {
    private final DashboardActivity screen;

    AccountTools(DashboardActivity screen) {
        this.screen = screen;
    }

    private void request(DashboardActivity.Work work) {
        screen.run(work, error -> {
            String code = error instanceof BackendClient.Failure failure ? failure.code : "";
            int message = switch (code) {
                case "share_conflict" -> R.string.share_conflict;
                case "mail_failed" -> R.string.share_mail_failed;
                case "invitation_unavailable" -> R.string.invite_unavailable;
                case "invalid_recipient" -> R.string.invalid_recipient;
                default -> R.string.could_not_load_data_check_your_internet_connection_and;
            };
            android.widget.Toast.makeText(screen, message, android.widget.Toast.LENGTH_LONG).show();
        });
    }

    private MaterialAlertDialogBuilder dialog(int title) {
        return new MaterialAlertDialogBuilder(screen).setTitle(title).setNegativeButton(R.string.close, null);
    }

    private EditText field(LinearLayout form, int label, String initial) {
        EditText input = screen.field(form, screen.getString(label), false);
        input.setText(initial);
        return input;
    }

    private String value(EditText input) {
        return input.getText().toString().trim();
    }

    void sharing(String device) {
        String path = "/v1/devices/" + Uri.encode(device) + "/shares";
        request(session -> {
            JSONObject result = screen.api.request("GET", path, session, null);
            return () -> showShares(device, path, result);
        });
    }

    private void showShares(String device, String path, JSONObject result) {
        LinearLayout form = screen.column();
        EditText email = field(form, R.string.email, "");
        email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        CheckBox send = new CheckBox(screen);
        send.setText(R.string.send_invitation);
        send.setEnabled(result.optBoolean("smtp"));
        form.addView(send);
        AlertDialog list = dialog(R.string.sharing).setView(screen.scroll(form)).create();
        screen.button(form, screen.getString(R.string.invite_viewer), () -> {
            String address = value(email);
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
                email.setError(screen.getString(R.string.invalid_format));
                return;
            }
            boolean mail = send.isChecked();
            String language = screen.getResources().getConfiguration().getLocales().get(0).getLanguage();
            request(session -> {
                JSONObject body = new JSONObject().put("email", address).put("send", mail).put("language", language);
                JSONObject response = screen.api.request("POST", path, session, body);
                String link = mail ? "" : BackendClient.BASE_URL + "/#invite=" + response.getString("token");
                return () -> {
                    list.dismiss();
                    if (mail) sharing(device);
                    else screen.showProtectedDialog(dialog(R.string.invite_link).setMessage(link)
                            .setPositiveButton(R.string.copy_link, (d,w) -> copyLink(link)));
                };
            });
        });
        JSONArray rows = result.optJSONArray("shares");
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            int state = switch (row.optString("status")) {
                case "active" -> R.string.active_profile;
                case "expired" -> R.string.share_expired;
                default -> R.string.share_pending;
            };
            String label = row.optString("email") + " · " + screen.getString(state);
            screen.button(form, label, () -> screen.showProtectedDialog(dialog(R.string.revoke_share).setMessage(label)
                    .setPositiveButton(R.string.remove, (d,w) -> request(session -> {
                        screen.api.request("DELETE", path + "/" + Uri.encode(row.getString("id")), session, null);
                        return () -> { list.dismiss(); sharing(device); };
                    }))));
        }
        screen.showProtectedDialog(list);
    }

    private void copyLink(String link) {
        ClipData clip = ClipData.newPlainText(screen.getString(R.string.invite_link), link);
        android.os.PersistableBundle flags = new android.os.PersistableBundle();
        flags.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(flags);
        screen.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
    }

    static String invitation(String text, String server) {
        String prefix = server + "/#invite=";
        String token = text.startsWith(prefix) ? text.substring(prefix.length()) : text;
        return token.matches("invite_[a-zA-Z0-9_-]{43}") ? token : "";
    }

    void accept() {
        LinearLayout form = screen.column();
        EditText link = field(form, R.string.invite_link, "");
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        AlertDialog prompt = dialog(R.string.accept_invite).setView(form).create();
        screen.button(form, screen.getString(R.string.accept_invite), () -> {
            String token = invitation(value(link), BackendClient.BASE_URL);
            if (token.isEmpty()) {
                link.setError(screen.getString(R.string.invalid_format));
                return;
            }
            request(session -> {
                String device = screen.api.request("POST", "/v1/invitations/accept", session, new JSONObject().put("token", token)).getString("device");
                return () -> { prompt.dismiss(); screen.invitedDevice(device); };
            });
        });
        screen.showProtectedDialog(prompt);
    }

    void places() {
        request(session -> {
            JSONArray rows = screen.api.request("GET", "/v1/places", session, null).getJSONArray("places");
            return () -> { screen.updatedPlaces(rows); showPlaces(rows); };
        });
    }

    private void showPlaces(JSONArray rows) {
        String[] labels = new String[rows.length()];
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            labels[i] = row.optString("name") + "\n" + row.optString("address");
        }
        screen.showProtectedDialog(dialog(R.string.places).setItems(labels, (d,i) -> {
            JSONObject row = rows.optJSONObject(i);
            edit(row, row.optString("latitude"), row.optString("longitude"));
        }).setPositiveButton(R.string.add_place, (d,w) -> edit(new JSONObject(), "", "")));
    }

    void newPlace(double latitude, double longitude) {
        if (Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180) {
            edit(new JSONObject(), Double.toString(latitude), Double.toString(longitude));
        }
    }

    private double coordinate(EditText input, int limit) {
        try {
            double number = Double.parseDouble(value(input).replace(',', '.'));
            if (Math.abs(number) <= limit) return number;
        } catch (NumberFormatException ignored) { }
        input.setError(screen.getString(R.string.invalid_format));
        return Double.NaN;
    }

    private void edit(JSONObject row, String latitude, String longitude) {
        LinearLayout form = screen.column();
        EditText name = field(form, R.string.place_name, row.optString("name"));
        EditText address = field(form, R.string.place_address, row.optString("address"));
        EditText lat = field(form, R.string.place_latitude, latitude);
        EditText lon = field(form, R.string.place_longitude, longitude);
        for (EditText field : new EditText[]{lat,lon}) {
            field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        }
        AlertDialog editor = dialog(R.string.places).setView(screen.scroll(form)).create();
        screen.button(form, screen.getString(R.string.find_address), () -> {
            String query = value(address);
            if (query.isBlank()) { address.requestFocus(); return; }
            request(session -> {
                JSONArray rows = screen.api.request("POST", "/v1/places/search", session, new JSONObject().put("address", query)).getJSONArray("results");
                return () -> {
                    if (!editor.isShowing()) return;
                    if (rows.length() == 0) { address.setError(screen.getString(R.string.no_address)); return; }
                    String[] labels = new String[rows.length()];
                    for (int i = 0; i < rows.length(); i++) labels[i] = rows.optJSONObject(i).optString("address");
                    screen.showProtectedDialog(dialog(R.string.find_address).setItems(labels, (d,i) -> {
                        address.setText(labels[i]);
                        lat.setText(rows.optJSONObject(i).optString("latitude"));
                        lon.setText(rows.optJSONObject(i).optString("longitude"));
                    }));
                };
            });
        });
        screen.button(form, screen.getString(R.string.reverse_address), () -> {
            double x = coordinate(lat,90), y = coordinate(lon,180);
            if (Double.isNaN(x) || Double.isNaN(y)) return;
            request(session -> {
                JSONObject body = new JSONObject().put("latitude",x).put("longitude",y);
                String found = screen.api.request("POST", "/v1/places/reverse", session, body).getString("address");
                return () -> {
                    if (found.isBlank()) address.setError(screen.getString(R.string.no_address));
                    else address.setText(found);
                };
            });
        });
        String path = row.has("id") ? "/v1/places/" + Uri.encode(row.optString("id")) : "/v1/places";
        screen.button(form, screen.getString(R.string.save), () -> {
            double x = coordinate(lat,90), y = coordinate(lon,180);
            String title = value(name), location = value(address);
            if (title.isBlank() || title.length() > 120) { name.setError(screen.getString(R.string.invalid_format)); return; }
            if (Double.isNaN(x) || Double.isNaN(y)) return;
            request(session -> {
                JSONObject body = new JSONObject().put("name",title).put("address",location).put("latitude",x).put("longitude",y);
                screen.api.request(row.has("id") ? "PUT" : "POST", path, session, body);
                return reload(session, editor);
            });
        });
        if (row.has("id")) screen.button(form, screen.getString(R.string.remove), () ->
                screen.showProtectedDialog(dialog(R.string.remove_place).setMessage(row.optString("name"))
                        .setPositiveButton(R.string.remove, (d,w) -> request(session -> {
                            screen.api.request("DELETE", path, session, null);
                            return reload(session, editor);
                        }))));
        screen.showProtectedDialog(editor);
    }

    private Runnable reload(String session, AlertDialog editor) throws Exception {
        JSONArray rows = screen.api.request("GET", "/v1/places", session, null).getJSONArray("places");
        return () -> { editor.dismiss(); screen.updatedPlaces(rows); };
    }
}
