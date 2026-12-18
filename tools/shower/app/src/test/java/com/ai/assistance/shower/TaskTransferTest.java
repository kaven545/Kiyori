package com.ai.assistance.shower;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TaskTransferTest {
    static final class Tasks implements TaskTransfer.Operations {
        int sends;
        int waits;
        int delay;
        boolean reject;
        boolean identityChanged;

        public boolean matches(int task, int user, String pkg, int display) {
            int current = sends == 0 || waits < delay ? 169 : 0;
            return task == 45 && user == 10 && "demo.calc".equals(pkg) && current == display
                    && (sends == 0 || !identityChanged);
        }

        public boolean move(int task, int display) {
            sends++;
            return !reject;
        }

        public void awaitUpdate(int delayMs) { waits++; }

        TaskTransfer.Result run() {
            return TaskTransfer.move(this, 45, 10, "demo.calc", 169, 0);
        }
    }

    @Test public void wrongTaskUserPackageOrDisplayNeverSends() {
        Tasks tasks = new Tasks();
        TaskTransfer.Result mismatch = TaskTransfer.Result.SOURCE_MISMATCH;
        assertEquals(mismatch, TaskTransfer.move(tasks, 50, 10, "demo.calc", 169, 0));
        assertEquals(mismatch, TaskTransfer.move(tasks, 45, 0, "demo.calc", 169, 0));
        assertEquals(mismatch, TaskTransfer.move(tasks, 45, 10, "demo.notes", 169, 0));
        assertEquals(mismatch, TaskTransfer.move(tasks, 45, 10, "demo.calc", 168, 0));
        assertEquals(mismatch, TaskTransfer.move(tasks, 45, 10, "demo.calc", 169, 169));
        assertEquals(0, tasks.sends);
    }

    @Test public void publicationCanLagButMoveIsNeverReplayed() {
        Tasks tasks = new Tasks();
        tasks.delay = 2;
        assertEquals(TaskTransfer.Result.VERIFIED, tasks.run());
        assertEquals(2, tasks.waits);
        assertEquals(1, tasks.sends);
    }

    @Test public void changedIdentityAndMissingPostconditionCannotProveSuccess() {
        Tasks tasks = new Tasks();
        tasks.identityChanged = true;
        assertEquals(TaskTransfer.Result.UNCONFIRMED, tasks.run());
        assertEquals(1, tasks.sends);
        tasks = new Tasks();
        tasks.delay = 30;
        assertEquals(TaskTransfer.Result.UNCONFIRMED, tasks.run());
        assertEquals(3, tasks.waits);
        assertEquals(1, tasks.sends);
        tasks = new Tasks();
        tasks.reject = true;
        assertEquals(TaskTransfer.Result.REJECTED, tasks.run());
        assertEquals(1, tasks.sends);
        assertEquals(0, tasks.waits);
    }
}
