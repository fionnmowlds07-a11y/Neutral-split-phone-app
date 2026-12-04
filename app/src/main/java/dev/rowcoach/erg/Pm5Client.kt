package dev.rowcoach.erg

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.ParcelUuid
import java.util.UUID

data class FoundPm5(val address: String, val name: String, val rssi: Int)

/**
 * Bluetooth LE link to one PM5. Every callback is delivered on [handler]'s thread, and GATT
 * operations are queued and run one at a time (Android drops a write issued while another is
 * in flight). Permissions (BLUETOOTH_SCAN, BLUETOOTH_CONNECT) are checked by the caller.
 */
@SuppressLint("MissingPermission")
class Pm5Client(private val ctx: Context, private val handler: Handler, private val listener: Listener) {
    interface Listener {
        fun onFound(pm5: FoundPm5)
        fun onReady(name: String)
        /** The link dropped or never came up; [status] is the GATT status (0 after a clean close). */
        fun onDisconnected(status: Int)
        fun onPacket(uuid: UUID, bytes: ByteArray)
    }

    private val adapter get() = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    val bluetoothOn get() = adapter?.isEnabled == true

    private var scanning = false
    private var gatt: BluetoothGatt? = null
    private val queue = ArrayDeque<() -> Boolean>()
    private var busy = false

    // ---- Scan ----------------------------------------------------------------------------------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            val uuids = result.scanRecord?.serviceUuids.orEmpty()
            val isPm5 = ParcelUuid(Pm5.DISCOVERY_SERVICE) in uuids || name?.startsWith("PM5") == true
            if (!isPm5) return
            val found = FoundPm5(result.device.address, name ?: "PM5", result.rssi)
            handler.post { listener.onFound(found) }
        }
    }

    fun startScan(): Boolean {
        if (scanning) return true
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return false
        // No filter: older PM5 firmware doesn't always put the service UUID in the advert, so
        // devices are matched by UUID or by the "PM5 …" name in the callback.
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        scanning = true
        return true
    }

    fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    // ---- Connection ----------------------------------------------------------------------------

    fun connect(address: String) {
        close()
        val device = adapter?.getRemoteDevice(address) ?: return listener.onDisconnected(-1)
        gatt = device.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler)
    }

    /** Drops the link without reporting a disconnect. */
    fun close() {
        queue.clear(); busy = false
        gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
        gatt = null
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g != gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                close()
                listener.onDisconnected(status)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g != gatt) return
            val service = g.getService(Pm5.ROWING_SERVICE)
            if (status != BluetoothGatt.GATT_SUCCESS || service == null) {
                close()
                listener.onDisconnected(status.takeIf { it != 0 } ?: -2)
                return
            }
            service.getCharacteristic(Pm5.SAMPLE_RATE)?.let { c -> enqueue { write(g, c, byteArrayOf(Pm5.RATE_250_MS)) } }
            for (uuid in Pm5.NOTIFY) {
                val c = service.getCharacteristic(uuid) ?: continue
                enqueue { subscribe(g, c) }
            }
            enqueue {
                listener.onReady(g.device.name ?: "PM5")
                false // nothing in flight; move on
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = next()
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = next()

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            listener.onPacket(c.uuid, value)
        }

        @Deprecated("Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                listener.onPacket(c.uuid, c.value ?: return)
            }
        }
    }

    /** Each op returns true if it started an async GATT call (wait for its callback), false otherwise. */
    private fun enqueue(op: () -> Boolean) {
        queue.addLast(op)
        if (!busy) next()
    }

    private fun next() {
        busy = false
        while (queue.isNotEmpty()) {
            val op = queue.removeFirst()
            if (op()) { busy = true; return }
        }
    }

    @Suppress("DEPRECATION")
    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
        } else {
            c.value = value
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            g.writeCharacteristic(c)
        }

    @Suppress("DEPRECATION")
    private fun subscribe(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(Pm5.CCCD) ?: return false
        val v = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, v) == BluetoothGatt.GATT_SUCCESS
        } else {
            d.value = v
            g.writeDescriptor(d)
        }
    }
}
