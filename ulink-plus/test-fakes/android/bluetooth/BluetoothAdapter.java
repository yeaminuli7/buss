package android.bluetooth;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Host-test fake only; never included in the APK. */
public final class BluetoothAdapter {
    public static final String ACTION_DISCOVERY_FINISHED="android.bluetooth.adapter.action.DISCOVERY_FINISHED";
    public static final String ACTION_STATE_CHANGED="android.bluetooth.adapter.action.STATE_CHANGED";
    public static final String ACTION_REQUEST_ENABLE="android.bluetooth.adapter.action.REQUEST_ENABLE";
    public static final String ACTION_REQUEST_DISCOVERABLE="android.bluetooth.adapter.action.REQUEST_DISCOVERABLE";
    public static final String EXTRA_DISCOVERABLE_DURATION="android.bluetooth.adapter.extra.DISCOVERABLE_DURATION";
    public static final String EXTRA_STATE="android.bluetooth.adapter.extra.STATE";
    public static final int ERROR=-2147483648, STATE_OFF=10;
    private static final Map<String, BluetoothServerSocket> SERVERS = new ConcurrentHashMap<String, BluetoothServerSocket>();
    private static BluetoothAdapter defaultAdapter;
    private final String address;
    private final Set<BluetoothDevice> bonded = new LinkedHashSet<BluetoothDevice>();
    private final Map<String,BluetoothDevice> devices = new ConcurrentHashMap<String,BluetoothDevice>();
    private boolean enabled=true, discovering;
    private volatile UUID gateListenUuid;
    private volatile CountDownLatch listenEntered, listenRelease;
    public BluetoothAdapter(String address) { this.address = address; }
    public void gateNextListen(UUID uuid, CountDownLatch entered, CountDownLatch release) {
        gateListenUuid=uuid; listenEntered=entered; listenRelease=release;
    }
    public static BluetoothAdapter getDefaultAdapter(){return defaultAdapter;}
    public static void setDefaultAdapter(BluetoothAdapter adapter){defaultAdapter=adapter;}
    public boolean isEnabled(){return enabled;} public void setEnabled(boolean value){enabled=value;}
    public boolean isDiscovering(){return discovering;} public boolean startDiscovery(){discovering=true;return true;}
    public boolean cancelDiscovery(){discovering=false;return true;}
    public Set<BluetoothDevice> getBondedDevices(){return bonded;}
    public void addBonded(BluetoothDevice device){device.bond=12;bonded.add(device);devices.put(device.address,device);}
    public void removeBonded(BluetoothDevice device){device.bond=10;bonded.remove(device);}
    String address() { return address; }
    public BluetoothDevice getDevice(String remoteAddress) {
        BluetoothDevice old=devices.get(remoteAddress); if(old!=null)return old;
        BluetoothDevice made=new BluetoothDevice(this,remoteAddress); old=devices.putIfAbsent(remoteAddress,made);return old==null?made:old;
    }
    public BluetoothDevice getRemoteDevice(String remoteAddress){return getDevice(remoteAddress);}
    static String key(String address, UUID uuid) { return address + "/" + uuid.toString(); }
    static BluetoothServerSocket find(String address, UUID uuid) { return SERVERS.get(key(address, uuid)); }
    static void unregister(String address, UUID uuid, BluetoothServerSocket socket) {
        SERVERS.remove(key(address, uuid), socket);
    }
    public BluetoothServerSocket listenUsingInsecureRfcommWithServiceRecord(String name, UUID uuid) throws IOException {
        if (uuid.equals(gateListenUuid)) {
            CountDownLatch signal=listenEntered, wait=listenRelease;
            gateListenUuid=null;
            if(signal!=null)signal.countDown();
            try { if(wait!=null && !wait.await(5, TimeUnit.SECONDS))throw new IOException("listen gate timeout"); }
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
        }
        BluetoothServerSocket socket = new BluetoothServerSocket(this, uuid);
        if (SERVERS.putIfAbsent(key(address, uuid), socket) != null) throw new IOException("already listening");
        return socket;
    }
}
