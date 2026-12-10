package com.nudge.edge.plus;

/** Served by PlusRootService, which libsu runs as root. Root's counterpart of ShizukuBinderWrapper. */
interface IPlusRootService {
    /**
     * A binder that forwards every transaction to ServiceManager.getService(name), made from the root process,
     * so the system service sees root as the caller. Null if there is no such service.
     */
    IBinder systemService(String name);
}
