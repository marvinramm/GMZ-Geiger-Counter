// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

import org.json.JSONObject
import java.util.UUID

/** Constants of docs/PROTOCOL.md. */
object Protocol {
    const val VERSION = 1
    const val MAX_MESSAGE = 2048
    const val MAX_NAME = 20

    val SERVICE: UUID = uuid(1)
    val IDENTITY: UUID = uuid(2)
    val LIVE: UUID = uuid(3)
    val COMMAND: UUID = uuid(4)
    val RESPONSE: UUID = uuid(5)
    val DATA: UUID = uuid(6)

    private fun uuid(n: Int) = UUID.fromString("7a0b%04x-6d5a-4e0c-9a1e-474d5a303600".format(n))
}

/** Which hardware and firmware a device has. Readable without pairing. */
data class Identity(
    val proto: Int,
    val hardware: String,
    val revision: Int,
    val firmware: String,
    val serial: String,
    val name: String,
    val flashMb: Int,
) {
    val supported get() = proto == Protocol.VERSION

    /** The fixed Bluetooth name, independent of the name the user has given. */
    val bluetoothName get() = "GMZ-$serial"

    companion object {
        fun parse(json: JSONObject): Identity {
            val serial = json.optString("sn")
            return Identity(
                proto = json.getInt("proto"),
                hardware = json.optString("hw"),
                revision = json.optInt("rev"),
                firmware = json.optString("fw"),
                serial = serial,
                name = json.optString("name").ifBlank { "GMZ-$serial" },
                flashMb = json.optInt("flash"),
            )
        }
    }
}

/** The device has refused a command. [code] is one of the `err` values of the protocol. */
class DeviceException(val code: String) : Exception("Device: $code")
