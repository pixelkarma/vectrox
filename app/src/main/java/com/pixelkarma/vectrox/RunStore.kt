package com.pixelkarma.vectrox

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal class RunStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "run.bin"))

    fun read(game: Game): Boolean {
        return try {
            DataInputStream(file.openRead().buffered()).use { input ->
                require(input.readInt() == FORMAT)
                val level = input.readInt()
                val lives = input.readInt()
                val score = input.readLong()
                val player = input.readInt()
                val pattern = input.readInt()
                val cells = ByteArray(game.board.size).also(input::readFully)
                val batons = List(input.readUnsignedByte().also { require(it in 1..2) }) {
                    Baton(input.readDouble(), input.readDouble(), input.readDouble(), input.readDouble(),
                        input.readDouble(), input.readByte().toInt().also { require(it == -1 || it == 1) }, input.readDouble())
                }
                val sparks = List(input.readUnsignedByte().also { require(it in 1..6) }) {
                    val cell = input.readInt()
                    val direction = Direction.entries.getOrNull(input.readUnsignedByte()) ?: error("Invalid direction")
                    Spark(cell, direction, input.readBoolean())
                }
                require(input.read() == -1)
                game.restore(RunSnapshot(level, lives, score, player, pattern, cells, batons, sparks))
            }
            true
        } catch (_: FileNotFoundException) {
            false
        } catch (error: IOException) {
            Log.w("VECTROX", "Could not read saved game.", error)
            false
        } catch (error: IllegalStateException) {
            Log.w("VECTROX", "Could not restore saved game.", error)
            false
        } catch (error: IllegalArgumentException) {
            Log.w("VECTROX", "Could not restore saved game.", error)
            false
        }
    }

    fun write(snapshot: RunSnapshot) {
        try {
            val stream = file.startWrite()
            try {
                val output = DataOutputStream(stream.buffered())
                output.writeInt(FORMAT)
                output.writeInt(snapshot.level)
                output.writeInt(snapshot.lives)
                output.writeLong(snapshot.score)
                output.writeInt(snapshot.player)
                output.writeInt(snapshot.pattern)
                output.write(snapshot.cells)
                output.writeByte(snapshot.batons.size)
                for (baton in snapshot.batons) {
                    output.writeDouble(baton.x)
                    output.writeDouble(baton.y)
                    output.writeDouble(baton.vx)
                    output.writeDouble(baton.vy)
                    output.writeDouble(baton.angle)
                    output.writeByte(baton.spin)
                    output.writeDouble(baton.radius)
                }
                output.writeByte(snapshot.sparks.size)
                for (spark in snapshot.sparks) {
                    output.writeInt(spark.cell)
                    output.writeByte(spark.heading.ordinal)
                    output.writeBoolean(spark.clockwise)
                }
                output.flush()
                file.finishWrite(stream)
            } catch (error: IOException) {
                file.failWrite(stream)
                throw error
            }
        } catch (error: IOException) {
            Log.w("VECTROX", "Could not save game.", error)
        }
    }

    fun clear() = file.delete()

    companion object {
        private const val FORMAT = 0x56545801
    }
}
