package com.ai.assistance.shower;

/** A move acknowledgement is not evidence of where the task ended up. */
final class TaskTransfer {
    enum Result { VERIFIED, SOURCE_MISMATCH, REJECTED, UNCONFIRMED }

    interface Operations {
        boolean matches(int taskId, int userId, String packageName, int displayId);
        boolean move(int taskId, int displayId);
        void awaitUpdate(int delayMs);
    }

    static Result move(Operations operations, int taskId, int userId, String packageName,
            int sourceDisplayId, int targetDisplayId) {
        if (taskId <= 0 || userId < 0 || packageName == null || packageName.trim().isEmpty()
                || sourceDisplayId <= 0 || targetDisplayId < 0 || sourceDisplayId == targetDisplayId
                || !operations.matches(taskId, userId, packageName, sourceDisplayId)) {
            return Result.SOURCE_MISMATCH;
        }
        if (!operations.move(taskId, targetDisplayId)) return Result.REJECTED;
        // Window manager publication is asynchronous. Poll only the identity, never the move.
        for (int attempt = 0; attempt < 4; attempt++) {
            if (attempt > 0) operations.awaitUpdate(60 << (attempt - 1));
            if (operations.matches(taskId, userId, packageName, targetDisplayId)) return Result.VERIFIED;
        }
        return Result.UNCONFIRMED;
    }

    private TaskTransfer() {}
}
