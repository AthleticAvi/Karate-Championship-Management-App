package com.management.launcher;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * A Windows Job Object that ends its processes when its last handle closes.
 *
 * <p>This process holds the only handle, and Windows closes it however this process ends, so a
 * launcher killed in the Task Manager leaves no MongoDB behind. The handle is not inheritable, so
 * no child keeps the job open.
 */
@SuppressWarnings("restricted") // Native calls: the manifest and the tests allow them.
final class KillOnCloseJob {

  private static final int EXTENDED_LIMIT_INFORMATION = 9;
  private static final int LIMIT_KILL_ON_JOB_CLOSE = 0x2000;
  private static final int PROCESS_TERMINATE = 0x0001;
  private static final int PROCESS_SET_QUOTA = 0x0100;

  /** {@code JOBOBJECT_EXTENDED_LIMIT_INFORMATION} on 64-bit Windows. Only the flags are set. */
  private static final StructLayout LIMITS =
      MemoryLayout.structLayout(
          MemoryLayout.sequenceLayout(2, JAVA_LONG).withName("timeLimits"),
          JAVA_INT.withName("LimitFlags"),
          MemoryLayout.paddingLayout(4),
          MemoryLayout.sequenceLayout(5, JAVA_LONG).withName("restOfBasicLimits"),
          MemoryLayout.sequenceLayout(6, JAVA_LONG).withName("ioCounters"),
          MemoryLayout.sequenceLayout(4, JAVA_LONG).withName("memoryLimits"));

  private static final Linker LINKER = Linker.nativeLinker();
  private static final MemoryLayout CAPTURED = Linker.Option.captureStateLayout();

  private final SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
  private final MemorySegment job;

  KillOnCloseJob() {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment error = arena.allocate(CAPTURED);
      job =
          (MemorySegment)
              function("CreateJobObjectW", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS))
                  .invokeExact(error, MemorySegment.NULL, MemorySegment.NULL);
      require(job.address() != 0, "CreateJobObject", error);

      MemorySegment limits = arena.allocate(LIMITS);
      limits.set(
          JAVA_INT,
          LIMITS.byteOffset(MemoryLayout.PathElement.groupElement("LimitFlags")),
          LIMIT_KILL_ON_JOB_CLOSE);
      int set =
          (int)
              function(
                      "SetInformationJobObject",
                      FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT))
                  .invokeExact(
                      error, job, EXTENDED_LIMIT_INFORMATION, limits, (int) LIMITS.byteSize());
      require(set != 0, "SetInformationJobObject", error);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /** Puts a process in the job, for the rest of its life. */
  void add(ProcessHandle process) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment error = arena.allocate(CAPTURED);
      MemorySegment handle =
          (MemorySegment)
              function("OpenProcess", FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT))
                  .invokeExact(
                      error, PROCESS_SET_QUOTA | PROCESS_TERMINATE, 0, (int) process.pid());
      require(handle.address() != 0, "OpenProcess", error);
      try {
        int assigned =
            (int)
                function(
                        "AssignProcessToJobObject",
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
                    .invokeExact(error, job, handle);
        require(assigned != 0, "AssignProcessToJobObject", error);
      } finally {
        closeHandle(error, handle);
      }
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  private void closeHandle(MemorySegment error, MemorySegment handle) throws Throwable {
    int closed =
        (int)
            function("CloseHandle", FunctionDescriptor.of(JAVA_INT, ADDRESS))
                .invokeExact(error, handle);
    require(closed != 0, "CloseHandle", error);
  }

  private MethodHandle function(String name, FunctionDescriptor signature) {
    return LINKER.downcallHandle(
        kernel32.findOrThrow(name), signature, Linker.Option.captureCallState("GetLastError"));
  }

  private static void require(boolean succeeded, String call, MemorySegment error) {
    if (!succeeded) {
      int code =
          error.get(
              JAVA_INT, CAPTURED.byteOffset(MemoryLayout.PathElement.groupElement("GetLastError")));
      throw new IllegalStateException(call + " failed with Windows error " + code);
    }
  }

  private static IllegalStateException failure(Throwable cause) {
    return cause instanceof IllegalStateException known
        ? known
        : new IllegalStateException("The Windows job could not be set up", cause);
  }
}
