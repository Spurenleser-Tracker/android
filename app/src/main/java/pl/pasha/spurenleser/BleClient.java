package pl.pasha.spurenleser;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

@SuppressLint("MissingPermission")
public final class BleClient {
    public static final UUID SERVICE = UUID.fromString("7d710000-9332-4aa9-9946-91c0327c0001");
    private static final UUID COMMAND = UUID.fromString("7d710001-9332-4aa9-9946-91c0327c0001");
    private static final UUID RESPONSE = UUID.fromString("7d710002-9332-4aa9-9946-91c0327c0001");
    public interface Listener {
        void state(String text);
        void found(BluetoothDevice device, String name);
        void connected();
        void disconnected();
    }
    private final Context context;
    private Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic tx, rx;
    private boolean scanning, ready;
    private int mtu = 23, requestId, sent;
    private byte[] pending;
    private Consumer<String> result;
    private long deadline;
    private final Set<String> seen = new HashSet<>();
    private final Runnable timeout = this::connectionTimeout;
    private void connectionTimeout() {
        if (!ready) { listener.state(context.getString(R.string.could_not_establish_a_ble_connection_check_pairing_in)); disconnect(); }
    }
    public BleClient(Context context, Listener listener) {
        this.context = context; this.listener = listener;
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(bondReceiver, filter, Context.RECEIVER_EXPORTED);
        else context.registerReceiver(bondReceiver, filter);
    }
    public boolean available() { return adapter != null && adapter.isEnabled(); }
    public boolean ready() { return ready; }
    public String deviceAddress() { return gatt == null ? "" : gatt.getDevice().getAddress(); }
    public void scan() {
        if (!available()) { listener.state(context.getString(R.string.turn_on_bluetooth_on_your_phone)); return; }
        stopScan(); seen.clear(); scanning = true;
        adapter.getBluetoothLeScanner().startScan(Collections.singletonList(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build()),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
        listener.state(context.getString(R.string.searching_for_trackers));
        handler.postDelayed(this::stopScan, 12000);
    }
    public void stopScan() {
        if (scanning && available() && adapter.getBluetoothLeScanner() != null) adapter.getBluetoothLeScanner().stopScan(scanCallback);
        scanning = false;
    }
    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult scanResult) {
            handler.post(() -> {
                BluetoothDevice device = scanResult.getDevice();
                if (!scanning || !seen.add(device.getAddress())) return;
                listener.found(device, device.getName() == null ? "LilyGO Tracker" : device.getName());
            });
        }
        @Override public void onScanFailed(int code) { handler.post(() -> listener.state(context.getString(R.string.ble_scan_error) + code)); }
    };
    public void connect(BluetoothDevice device) {
        stopScan(); disconnect(); listener.state(context.getString(R.string.connecting_and_pairing_securely));
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE);
        handler.postDelayed(timeout, 45000);
    }
    private final BroadcastReceiver bondReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) {
            BluetoothDevice device = Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                    : intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (gatt == null || !gatt.getDevice().equals(device)) return;
            int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
            if (state == BluetoothDevice.BOND_BONDED) gatt.discoverServices();
            else if (state == BluetoothDevice.BOND_NONE) listener.state(context.getString(R.string.pairing_cancelled_connect_again));
        }
    };
    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt current, int status, int newState) {
            handler.post(() -> {
                if (gatt != current) return;
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    disconnect(); listener.state(context.getString(R.string.ble_disconnected) + status + ")"); return;
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    if (current.getDevice().getBondState() == BluetoothDevice.BOND_BONDED) current.discoverServices();
                    else if (current.getDevice().getBondState() == BluetoothDevice.BOND_NONE) current.getDevice().createBond();
                }
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt current, int status) {
            handler.post(() -> {
                if (gatt != current || ready) return;
                BluetoothGattService service = current.getService(SERVICE);
                if (status != 0 || service == null) { listener.state(context.getString(R.string.tracker_service_not_found)); disconnect(); return; }
                tx = service.getCharacteristic(COMMAND); rx = service.getCharacteristic(RESPONSE);
                if (tx == null || rx == null) { disconnect(); return; }
                if (!current.requestMtu(517)) finishConnect();
            });
        }
        @Override public void onMtuChanged(BluetoothGatt current, int value, int status) {
            handler.post(() -> { if (gatt == current) { if (status == 0) mtu = value; if (!ready) finishConnect(); } });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt current, BluetoothGattCharacteristic characteristic, int status) {
            handler.post(() -> {
                if (gatt != current || pending == null) return;
                if (status != 0) { finish("ERR BLE_WRITE_" + status); return; }
                if (sent < pending.length) writeChunk(); else handler.postDelayed(BleClient.this::readReply, 100);
            });
        }
        @Override public void onCharacteristicRead(BluetoothGatt current, BluetoothGattCharacteristic characteristic, byte[] value, int status) {
            handler.post(() -> received(current, value, status));
        }
        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicRead(BluetoothGatt current, BluetoothGattCharacteristic characteristic, int status) {
            if (Build.VERSION.SDK_INT < 33) {
                byte[] value = characteristic.getValue();
                handler.post(() -> received(current, value, status));
            }
        }
    };
    private void finishConnect() { ready = true; handler.removeCallbacks(timeout); listener.connected(); }
    public void request(String command, Consumer<String> callback) {
        if (!ready) { callback.accept("ERR DISCONNECTED"); return; }
        if (pending != null) { callback.accept("ERR BUSY"); return; }
        if (command.contains("\n") || command.contains("\r") || !StandardCharsets.US_ASCII.newEncoder().canEncode(command)) {
            callback.accept("ERR COMMAND_ENCODING"); return;
        }
        String frame = (++requestId) + " " + command + "\n";
        if (frame.length() > 511) { callback.accept("ERR COMMAND_TOO_LONG"); return; }
        result = callback; pending = frame.getBytes(StandardCharsets.US_ASCII); sent = 0;
        deadline = SystemClock.elapsedRealtime() + 15000;
        handler.postDelayed(() -> { if (pending != null && SystemClock.elapsedRealtime() >= deadline) { finish("ERR TIMEOUT"); disconnect(); } }, 15100);
        writeChunk();
    }
    @SuppressWarnings("deprecation")
    private void writeChunk() {
        if (gatt == null || pending == null) return;
        int size = Math.min(Math.min(mtu - 3, 180), pending.length - sent);
        byte[] chunk = Arrays.copyOfRange(pending, sent, sent + size); sent += size;
        boolean started;
        if (Build.VERSION.SDK_INT >= 33) started = gatt.writeCharacteristic(tx, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS;
        else { tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT); tx.setValue(chunk); started = gatt.writeCharacteristic(tx); }
        if (!started) finish("ERR BLE_WRITE_START");
    }
    private void readReply() {
        if (pending == null || gatt == null) return;
        if (SystemClock.elapsedRealtime() > deadline) { finish("ERR TIMEOUT"); return; }
        if (!gatt.readCharacteristic(rx)) finish("ERR BLE_READ_START");
    }
    private void received(BluetoothGatt current, byte[] value, int status) {
        if (current != gatt || pending == null) return;
        if (status != 0 || value == null) { finish("ERR BLE_READ_" + status); return; }
        String text = new String(value, StandardCharsets.US_ASCII), prefix = requestId + " ";
        if (text.startsWith(prefix)) finish(text.substring(prefix.length()));
        else handler.postDelayed(this::readReply, 100);
    }
    private void finish(String reply) {
        Consumer<String> cb = result; result = null; pending = null;
        if (cb != null) cb.accept(reply);
    }
    public void disconnect() {
        ready = false; handler.removeCallbacks(timeout); mtu = 23;
        BluetoothGatt old = gatt; gatt = null; tx = null; rx = null;
        if (old != null) { old.disconnect(); old.close(); }
        finish("ERR DISCONNECTED"); listener.disconnected();
    }
    public void close() { stopScan(); disconnect(); handler.removeCallbacksAndMessages(null); context.unregisterReceiver(bondReceiver); }
}
