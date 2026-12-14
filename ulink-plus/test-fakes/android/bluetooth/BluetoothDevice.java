package android.bluetooth;

import java.io.IOException;
import java.util.UUID;
import android.os.Parcelable;

/** Host-test fake only. */
public final class BluetoothDevice implements Parcelable {
    public static final String ACTION_FOUND="android.bluetooth.device.action.FOUND";
    public static final String ACTION_BOND_STATE_CHANGED="android.bluetooth.device.action.BOND_STATE_CHANGED";
    public static final String EXTRA_DEVICE="android.bluetooth.device.extra.DEVICE";
    public static final String EXTRA_BOND_STATE="android.bluetooth.device.extra.BOND_STATE";
    public static final int ERROR=-2147483648, BOND_NONE=10, BOND_BONDING=11, BOND_BONDED=12;
    final BluetoothAdapter local;
    final String address;
    int bond=BOND_NONE;
    private String name;
    BluetoothDevice(BluetoothAdapter local, String address) { this.local = local; this.address = address; this.name = "Device " + address; }
    public String getAddress() { return address; }
    public String getName() { return name; }
    public void setName(String value) { name = value; }
    public int getBondState() { return bond; }
    public boolean createBond(){if(bond==BOND_BONDED)return false;bond=BOND_BONDING;return true;}
    public BluetoothSocket createInsecureRfcommSocketToServiceRecord(UUID uuid) throws IOException {
        return new BluetoothSocket(local, this, uuid);
    }
}
