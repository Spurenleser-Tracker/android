package pl.pasha.spurenleser;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.PhoneNumberUtils;
import android.telephony.SmsManager;
import android.telephony.SmsMessage;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.UUID;

final class WizardSms implements AutoCloseable {
    interface Listener {
        void sent(boolean success);
        void received(String body);
    }

    private final Activity activity;
    private final Listener listener;
    private final ArrayList<PendingIntent> sentIntents = new ArrayList<>();
    private BroadcastReceiver incoming;
    private BroadcastReceiver sentReceiver;

    WizardSms(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    static boolean supported(Context context) {
        PackageManager manager = context.getPackageManager();
        return manager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
                && (Build.VERSION.SDK_INT < 33 || manager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING));
    }

    void listen(String phone) {
        stopListening();
        String expected = normalize(phone);
        if (expected.isEmpty()) throw new IllegalArgumentException("Invalid phone number");
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (incoming != this || !Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
                SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
                if (messages == null || messages.length == 0) return;
                StringBuilder body = new StringBuilder();
                for (SmsMessage message : messages) {
                    if (message == null || !expected.equals(normalize(message.getOriginatingAddress()))) return;
                    String part = message.getMessageBody();
                    if (part == null) return;
                    body.append(part);
                }
                stopListening();
                listener.received(body.toString());
            }
        };
        IntentFilter filter = new IntentFilter(Telephony.Sms.Intents.SMS_RECEIVED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            activity.registerReceiver(receiver, filter, Manifest.permission.BROADCAST_SMS, null, Context.RECEIVER_EXPORTED);
        } else {
            activity.registerReceiver(receiver, filter, Manifest.permission.BROADCAST_SMS, null);
        }
        incoming = receiver;
    }

    void send(String phone, String text, int subscriptionId) {
        stopSending();
        String destination = normalize(phone);
        if (destination.isEmpty() || text == null || text.isEmpty()) {
            listener.sent(false);
            return;
        }
        try {
            int selected = subscriptionId == -1 ? SmsManager.getDefaultSmsSubscriptionId() : subscriptionId;
            if (selected < 0 || selected == Integer.MAX_VALUE) {
                listener.sent(false);
                return;
            }
            SmsManager manager;
            if (Build.VERSION.SDK_INT >= 31) {
                SmsManager base = activity.getSystemService(SmsManager.class);
                if (base == null) {
                    listener.sent(false);
                    return;
                }
                manager = base.createForSubscriptionId(selected);
            } else {
                manager = SmsManager.getSmsManagerForSubscriptionId(selected);
            }
            ArrayList<String> parts = manager.divideMessage(text);
            if (parts.isEmpty()) {
                listener.sent(false);
                return;
            }
            String action = activity.getPackageName() + ".SMS_SENT." + UUID.randomUUID();
            BitSet completed = new BitSet(parts.size());
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    if (!action.equals(intent.getAction())) return;
                    int part = intent.getIntExtra("part", -1);
                    if (part < 0 || part >= parts.size() || completed.get(part)) return;
                    if (getResultCode() != Activity.RESULT_OK) {
                        stopSending();
                        listener.sent(false);
                        return;
                    }
                    completed.set(part);
                    if (completed.cardinality() == parts.size()) {
                        stopSending();
                        listener.sent(true);
                    }
                }
            };
            ContextCompat.registerReceiver(activity, receiver, new IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED);
            sentReceiver = receiver;
            for (int i = 0; i < parts.size(); i++) {
                Intent result = new Intent(action).setPackage(activity.getPackageName()).putExtra("part", i);
                sentIntents.add(PendingIntent.getBroadcast(activity, i, result,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            }
            if (parts.size() == 1) {
                manager.sendTextMessage(destination, null, parts.get(0), sentIntents.get(0), null);
            } else {
                manager.sendMultipartTextMessage(destination, null, parts, sentIntents, null);
            }
        } catch (RuntimeException error) {
            stopSending();
            listener.sent(false);
        }
    }

    private static String normalize(String phone) {
        if (phone == null || !phone.matches("[+0-9 ()\\-./]+")) return "";
        String number = PhoneNumberUtils.normalizeNumber(phone);
        if (number.startsWith("00")) number = "+" + number.substring(2);
        return number.matches("\\+?[0-9]{5,15}") ? number : "";
    }

    private void stopListening() {
        if (incoming != null) {
            activity.unregisterReceiver(incoming);
            incoming = null;
        }
    }

    private void stopSending() {
        if (sentReceiver != null) {
            activity.unregisterReceiver(sentReceiver);
            sentReceiver = null;
        }
        for (PendingIntent intent : sentIntents) intent.cancel();
        sentIntents.clear();
    }

    @Override public void close() {
        stopListening();
        stopSending();
    }
}
