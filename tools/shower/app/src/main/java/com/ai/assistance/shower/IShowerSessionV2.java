package com.ai.assistance.shower;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.view.MotionEvent;
import android.view.Surface;

/**
 * Shower V2 版本化会话接口（向后兼容 IShowerService V1）。
 * 所有大载荷（语义树与静态截图）经 ParcelFileDescriptor 管道异步写出，避免 Binder 1MB 限制与阻塞停止命令。
 */
public interface IShowerSessionV2 extends IInterface {

    int PREVIEW_MODE_H264 = 1;
    int PREVIEW_MODE_NATIVE_MIRROR = 2;

    long CAP_TARGET_VERIFIED = 1L << 0;
    long CAP_SEMANTIC_TREE = 1L << 1;
    long CAP_NODE_ACTIONS = 1L << 2;
    long CAP_NODE_SET_TEXT = 1L << 3;
    long CAP_ZERO_JITTER_CAPTURE = 1L << 4;
    long CAP_NATIVE_SURFACE_MIRROR = 1L << 5;
    long CAP_MULTI_TOUCH = 1L << 6;
    long CAP_PER_DISPLAY_WAKELOCK = 1L << 7;
    long CAP_LOCAL_IME = 1L << 8;
    long CAP_MOVE_TASK_VERIFIED = 1L << 9;
    long CAP_AUTOMATION_IME = 1L << 10;

    String openDisplay(int width, int height, int dpi, int bitrateKbps, String ownerKey) throws RemoteException;

    String launchAppVerified(String sessionHandle, String packageName, String launchMode, long timeoutMs) throws RemoteException;

    String listOwnedWindows(String sessionHandle) throws RemoteException;

    ParcelFileDescriptor observe(
            String sessionHandle,
            boolean includeScreenshot,
            boolean includeTree,
            int maxImageBytes,
            long expectedGeometryRevision,
            long deadlineUptimeMs
    ) throws RemoteException;

    String perform(String sessionHandle, String ticketJson, String actionJson) throws RemoteException;

    String queryReceipt(String sessionHandle, String requestId) throws RemoteException;

    String revoke(String sessionHandle, long newControlEpoch) throws RemoteException;

    boolean attachPreview(
            String sessionHandle,
            long previewEpoch,
            int mode,
            IBinder videoSink,
            Surface mirrorSurface
    ) throws RemoteException;

    boolean detachPreview(String sessionHandle, long previewEpoch) throws RemoteException;

    String moveTaskVerified(
            String sessionHandle,
            int taskId,
            int userId,
            String packageName,
            int targetDisplayId
    ) throws RemoteException;

    boolean releaseDisplay(String sessionHandle, String closePolicy) throws RemoteException;

    boolean injectMultiTouch(String sessionHandle, MotionEvent event) throws RemoteException;

    abstract class Stub extends Binder implements IShowerSessionV2 {

        public static final String DESCRIPTOR = "com.kiyori.shower.IShowerSessionV2";
        static final int TRANSACTION_openDisplay = IBinder.FIRST_CALL_TRANSACTION;
        static final int TRANSACTION_launchAppVerified = IBinder.FIRST_CALL_TRANSACTION + 1;
        static final int TRANSACTION_listOwnedWindows = IBinder.FIRST_CALL_TRANSACTION + 2;
        static final int TRANSACTION_observe = IBinder.FIRST_CALL_TRANSACTION + 3;
        static final int TRANSACTION_perform = IBinder.FIRST_CALL_TRANSACTION + 4;
        static final int TRANSACTION_queryReceipt = IBinder.FIRST_CALL_TRANSACTION + 5;
        static final int TRANSACTION_revoke = IBinder.FIRST_CALL_TRANSACTION + 6;
        static final int TRANSACTION_attachPreview = IBinder.FIRST_CALL_TRANSACTION + 7;
        static final int TRANSACTION_detachPreview = IBinder.FIRST_CALL_TRANSACTION + 8;
        static final int TRANSACTION_moveTaskVerified = IBinder.FIRST_CALL_TRANSACTION + 9;
        static final int TRANSACTION_releaseDisplay = IBinder.FIRST_CALL_TRANSACTION + 10;
        static final int TRANSACTION_injectMultiTouch = IBinder.FIRST_CALL_TRANSACTION + 11;

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IShowerSessionV2 asInterface(IBinder obj) {
            if (obj == null) {
                return null;
            }
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IShowerSessionV2) {
                return (IShowerSessionV2) iin;
            }
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            switch (code) {
                case INTERFACE_TRANSACTION: {
                    reply.writeString(DESCRIPTOR);
                    return true;
                }
                case TRANSACTION_openDisplay: {
                    data.enforceInterface(DESCRIPTOR);
                    int width = data.readInt();
                    int height = data.readInt();
                    int dpi = data.readInt();
                    int bitrate = data.readInt();
                    String ownerKey = data.readString();
                    String result = openDisplay(width, height, dpi, bitrate, ownerKey);
                    reply.writeNoException();
                    reply.writeString(result);
                    return true;
                }
                case TRANSACTION_launchAppVerified: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    String pkg = data.readString();
                    String mode = data.readString();
                    long timeoutMs = data.readLong();
                    String result = launchAppVerified(handle, pkg, mode, timeoutMs);
                    reply.writeNoException();
                    reply.writeString(result);
                    return true;
                }
                case TRANSACTION_listOwnedWindows: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    String result = listOwnedWindows(handle);
                    reply.writeNoException();
                    reply.writeString(result);
                    return true;
                }
                case TRANSACTION_observe: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    boolean includeScreenshot = data.readInt() != 0;
                    boolean includeTree = data.readInt() != 0;
                    int maxImageBytes = data.readInt();
                    long expectedGeomRev = data.readLong();
                    long deadlineUptimeMs = data.readLong();
                    ParcelFileDescriptor pfd = observe(
                            handle,
                            includeScreenshot,
                            includeTree,
                            maxImageBytes,
                            expectedGeomRev,
                            deadlineUptimeMs
                    );
                    reply.writeNoException();
                    if (pfd != null) {
                        reply.writeInt(1);
                        pfd.writeToParcel(reply, ParcelFileDescriptor.PARCELABLE_WRITE_RETURN_VALUE);
                    } else {
                        reply.writeInt(0);
                    }
                    return true;
                }
                case TRANSACTION_perform: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    String ticketJson = data.readString();
                    String actionJson = data.readString();
                    String result = perform(handle, ticketJson, actionJson);
                    reply.writeNoException();
                    reply.writeString(result);
                    return true;
                }
                case TRANSACTION_queryReceipt: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    String requestId = data.readString();
                    String result = queryReceipt(handle, requestId);
                    reply.writeNoException();
                    reply.writeString(result);
                    return true;
                }
                case TRANSACTION_revoke: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    long newControlEpoch = data.readLong();
                    String result = revoke(handle, newControlEpoch);
                    reply.writeNoException();
                    reply.writeString(result);
                    return true;
                }
                case TRANSACTION_attachPreview: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    long previewEpoch = data.readLong();
                    int mode = data.readInt();
                    IBinder sink = data.readStrongBinder();
                    Surface surface = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
                    boolean ok = attachPreview(handle, previewEpoch, mode, sink, surface);
                    reply.writeNoException();
                    reply.writeInt(ok ? 1 : 0);
                    return true;
                }
                case TRANSACTION_detachPreview: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    long previewEpoch = data.readLong();
                    boolean ok = detachPreview(handle, previewEpoch);
                    reply.writeNoException();
                    reply.writeInt(ok ? 1 : 0);
                    return true;
                }
                case TRANSACTION_moveTaskVerified: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    int taskId = data.readInt();
                    int userId = data.readInt();
                    String pkg = data.readString();
                    int targetDisplayId = data.readInt();
                    String result = moveTaskVerified(handle, taskId, userId, pkg, targetDisplayId);
                    reply.writeNoException();
                    reply.writeString(result);
                    return true;
                }
                case TRANSACTION_releaseDisplay: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    String closePolicy = data.readString();
                    boolean ok = releaseDisplay(handle, closePolicy);
                    reply.writeNoException();
                    reply.writeInt(ok ? 1 : 0);
                    return true;
                }
                case TRANSACTION_injectMultiTouch: {
                    data.enforceInterface(DESCRIPTOR);
                    String handle = data.readString();
                    MotionEvent event = data.readInt() != 0 ? MotionEvent.CREATOR.createFromParcel(data) : null;
                    boolean ok = false;
                    try {
                        ok = injectMultiTouch(handle, event);
                    } finally {
                        if (event != null) {
                            event.recycle();
                        }
                    }
                    reply.writeNoException();
                    reply.writeInt(ok ? 1 : 0);
                    return true;
                }
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static final class Proxy implements IShowerSessionV2 {
            private final IBinder remote;

            Proxy(IBinder remote) {
                this.remote = remote;
            }

            @Override
            public IBinder asBinder() {
                return remote;
            }

            @Override
            public String openDisplay(int width, int height, int dpi, int bitrateKbps, String ownerKey) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(width);
                    data.writeInt(height);
                    data.writeInt(dpi);
                    data.writeInt(bitrateKbps);
                    data.writeString(ownerKey);
                    remote.transact(TRANSACTION_openDisplay, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public String launchAppVerified(String sessionHandle, String packageName, String launchMode, long timeoutMs) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeString(packageName);
                    data.writeString(launchMode);
                    data.writeLong(timeoutMs);
                    remote.transact(TRANSACTION_launchAppVerified, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public String listOwnedWindows(String sessionHandle) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    remote.transact(TRANSACTION_listOwnedWindows, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public ParcelFileDescriptor observe(
                    String sessionHandle,
                    boolean includeScreenshot,
                    boolean includeTree,
                    int maxImageBytes,
                    long expectedGeometryRevision,
                    long deadlineUptimeMs
            ) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeInt(includeScreenshot ? 1 : 0);
                    data.writeInt(includeTree ? 1 : 0);
                    data.writeInt(maxImageBytes);
                    data.writeLong(expectedGeometryRevision);
                    data.writeLong(deadlineUptimeMs);
                    remote.transact(TRANSACTION_observe, data, reply, 0);
                    reply.readException();
                    if (reply.readInt() != 0) {
                        return ParcelFileDescriptor.CREATOR.createFromParcel(reply);
                    }
                    return null;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public String perform(String sessionHandle, String ticketJson, String actionJson) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeString(ticketJson);
                    data.writeString(actionJson);
                    remote.transact(TRANSACTION_perform, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public String queryReceipt(String sessionHandle, String requestId) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeString(requestId);
                    remote.transact(TRANSACTION_queryReceipt, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public String revoke(String sessionHandle, long newControlEpoch) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeLong(newControlEpoch);
                    remote.transact(TRANSACTION_revoke, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public boolean attachPreview(
                    String sessionHandle,
                    long previewEpoch,
                    int mode,
                    IBinder videoSink,
                    Surface mirrorSurface
            ) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeLong(previewEpoch);
                    data.writeInt(mode);
                    data.writeStrongBinder(videoSink);
                    if (mirrorSurface != null) {
                        data.writeInt(1);
                        mirrorSurface.writeToParcel(data, 0);
                    } else {
                        data.writeInt(0);
                    }
                    remote.transact(TRANSACTION_attachPreview, data, reply, 0);
                    reply.readException();
                    return reply.readInt() != 0;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public boolean detachPreview(String sessionHandle, long previewEpoch) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeLong(previewEpoch);
                    remote.transact(TRANSACTION_detachPreview, data, reply, 0);
                    reply.readException();
                    return reply.readInt() != 0;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public String moveTaskVerified(
                    String sessionHandle,
                    int taskId,
                    int userId,
                    String packageName,
                    int targetDisplayId
            ) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeInt(taskId);
                    data.writeInt(userId);
                    data.writeString(packageName);
                    data.writeInt(targetDisplayId);
                    remote.transact(TRANSACTION_moveTaskVerified, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public boolean releaseDisplay(String sessionHandle, String closePolicy) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    data.writeString(closePolicy);
                    remote.transact(TRANSACTION_releaseDisplay, data, reply, 0);
                    reply.readException();
                    return reply.readInt() != 0;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public boolean injectMultiTouch(String sessionHandle, MotionEvent event) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(sessionHandle);
                    if (event != null) {
                        data.writeInt(1);
                        event.writeToParcel(data, 0);
                    } else {
                        data.writeInt(0);
                    }
                    remote.transact(TRANSACTION_injectMultiTouch, data, reply, 0);
                    reply.readException();
                    return reply.readInt() != 0;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
