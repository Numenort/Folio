package com.folio.files.shizuku

import android.os.Parcel
import android.os.Parcelable

/**
 * Lightweight Parcelable DTO transferred across Shizuku UserService Binder IPC.
 * Avoids reflection or plugin overhead while transferring batch directory entries quickly.
 */
data class ShizukuFileEntry(
    val path: String,
    val name: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val isSymlink: Boolean,
    val childCount: Int
) : Parcelable {

    constructor(parcel: Parcel) : this(
        path = parcel.readString().orEmpty(),
        name = parcel.readString().orEmpty(),
        parentPath = parcel.readString().orEmpty(),
        isDirectory = parcel.readByte() != 0.toByte(),
        size = parcel.readLong(),
        lastModified = parcel.readLong(),
        isSymlink = parcel.readByte() != 0.toByte(),
        childCount = parcel.readInt()
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeString(path)
        parcel.writeString(name)
        parcel.writeString(parentPath)
        parcel.writeByte(if (isDirectory) 1 else 0)
        parcel.writeLong(size)
        parcel.writeLong(lastModified)
        parcel.writeByte(if (isSymlink) 1 else 0)
        parcel.writeInt(childCount)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<ShizukuFileEntry> {
        override fun createFromParcel(parcel: Parcel): ShizukuFileEntry = ShizukuFileEntry(parcel)
        override fun newArray(size: Int): Array<ShizukuFileEntry?> = arrayOfNulls(size)
    }
}
