package pl.pasha.spurenleser;

import android.content.Context;

final class UiText {
    private UiText() { }

    static void localizeMap(android.webkit.WebView view) {
        Context context = view.getContext();
        org.json.JSONArray labels = new org.json.JSONArray();
        labels.put(context.getResources().getConfiguration().getLocales().get(0).toLanguageTag());
        for (int id : new int[]{R.string.map_accessibility, R.string.map_offline,
                R.string.route_start, R.string.route_end, R.string.zoom_in, R.string.zoom_out}) {
            labels.put(context.getString(id));
        }
        view.evaluateJavascript("setLanguage(" + labels + ")", null);
    }

    static String error(Context context, Exception error) {
        String message = error.getMessage();
        if (message == null) return context.getString(R.string.operation_failed);
        if (message.startsWith("Response not authenticated: ")) return context.getString(R.string.response_not_authenticated)
                + (message.endsWith("invalid format") ? context.getString(R.string.invalid_format) : message.substring(28));
        return switch (message) {
            case "Use an HTTPS server address without credentials, query parameters or #, up to 127 characters." -> context.getString(R.string.use_an_https_server_address_without_credentials_query_parameters);
            case "Invalid device response" -> context.getString(R.string.invalid_device_response);
            case "invalid format" -> context.getString(R.string.invalid_format);
            case "Response signature does not match" -> context.getString(R.string.response_signature_does_not_match);
            case "Invalid settings command" -> context.getString(R.string.invalid_settings_command);
            case "These characters cannot be sent in an SMS command" -> context.getString(R.string.these_characters_cannot_be_sent_in_an_sms_command);
            case "The changes do not fit in one SMS. Save fewer settings at a time." -> context.getString(R.string.the_changes_do_not_fit_in_one_sms_save);
            case "Enter a number with a country code, for example +48…" -> context.getString(R.string.enter_a_number_with_a_country_code_for_example);
            default -> message;
        };
    }
}
