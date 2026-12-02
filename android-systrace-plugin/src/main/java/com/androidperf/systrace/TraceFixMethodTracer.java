package com.androidperf.systrace;

import com.androidperf.systrace.tools.Constants;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.AdviceAdapter;

import java.util.ArrayList;
import java.util.List;

public class TraceFixMethodTracer extends ClassVisitor {
    static final int TRACE_API_LEVEL = 18;
    private final boolean guardTraceApi;
    private final int asmApi;
    private final boolean traceConstructors;
    private final boolean traceClassInitializers;
    private final boolean traceSyntheticMethods;
    private final boolean traceBridgeMethods;
    private String className;

    public TraceFixMethodTracer(int api, ClassVisitor cv) {
        this(api, cv, true, true, false, false);
    }

    public TraceFixMethodTracer(
            int api,
            ClassVisitor cv,
            boolean traceConstructors,
            boolean traceClassInitializers,
            boolean traceSyntheticMethods,
            boolean traceBridgeMethods) {
        this(api, cv, traceConstructors, traceClassInitializers, traceSyntheticMethods, traceBridgeMethods, false);
    }

    TraceFixMethodTracer(int api, ClassVisitor cv, boolean traceConstructors, boolean traceClassInitializers,
                         boolean traceSyntheticMethods, boolean traceBridgeMethods, boolean guardTraceApi) {
        super(api, cv);
        this.guardTraceApi = guardTraceApi;
        this.asmApi = api;
        this.traceConstructors = traceConstructors;
        this.traceClassInitializers = traceClassInitializers;
        this.traceSyntheticMethods = traceSyntheticMethods;
        this.traceBridgeMethods = traceBridgeMethods;
    }

    @Override
    public void visit(int version, int access, String name, String signature,
                      String superName, String[] interfaces) {
        super.visit(version, access, name, signature, superName, interfaces);
        this.className = name.replace("/", ".");
    }

    @Override
    public MethodVisitor visitMethod(
            int access,
            String name,
            String desc,
            String signature,
            String[] exceptions) {
        MethodVisitor methodVisitor = cv.visitMethod(access, name, desc, signature, exceptions);
        if (methodVisitor == null || !shouldTraceMethod(access, name)) {
            return methodVisitor;
        }
        return new AdviceAdapter(asmApi, methodVisitor, access, name, desc) {
            private final Label handler = new Label();
            private final List<Label> returns = new ArrayList<>();
            private final boolean constructor = "<init>".equals(name);
            private int returnOpcode;
            private Label protectedStart;
            private boolean hasProtectedCode;

            @Override
            protected void onMethodEnter() {
                emitTraceCall(true);
                startProtection();
            }

            private void startProtection() {
                protectedStart = new Label();
                mv.visitLabel(protectedStart);
            }

            private void finishProtection() {
                if (protectedStart != null) {
                    Label end = new Label();
                    mv.visitLabel(end);
                    mv.visitTryCatchBlock(protectedStart, end, handler, null);
                    hasProtectedCode = true;
                    protectedStart = null;
                }
            }

            @Override
            public void visitFrame(int type, int numLocal, Object[] local, int numStack, Object[] stack) {
                super.visitFrame(type, numLocal, local, numStack, stack);
                // AGP supplies expanded frames. A constructor may initialize this on
                // different branches. Its pre-super blocks must never enter our handler.
                if (constructor && type == F_NEW) {
                    if (containsUninitializedThis(local, numLocal) || containsUninitializedThis(stack, numStack)) {
                        finishProtection();
                    } else if (protectedStart == null) {
                        startProtection();
                    }
                }
            }

            @Override
            public void visitInsn(int opcode) {
                if (opcode >= IRETURN && opcode <= RETURN) {
                    // Run our close outside app handlers and the synthetic catch-all.
                    // Distinct targets preserve the operand stack of each original return.
                    Label target = new Label();
                    returns.add(target);
                    returnOpcode = opcode;
                    mv.visitJumpInsn(GOTO, target);
                } else {
                    super.visitInsn(opcode);
                }
            }

            @Override
            public void visitMaxs(int maxStack, int maxLocals) {
                finishProtection();
                for (Label target : returns) {
                    mv.visitLabel(target);
                    emitTraceCall(false);
                    mv.visitInsn(returnOpcode);
                }
                if (hasProtectedCode) {
                    mv.visitLabel(handler);
                    emitTraceCall(false);
                    mv.visitInsn(ATHROW);
                }
                super.visitMaxs(maxStack, maxLocals);
            }

            private void emitTraceCall(boolean begin) {
                Label skip = new Label();
                if (guardTraceApi) {
                    mv.visitFieldInsn(GETSTATIC, "android/os/Build$VERSION", "SDK_INT", "I");
                    mv.visitIntInsn(BIPUSH, TRACE_API_LEVEL);
                    mv.visitJumpInsn(IF_ICMPLT, skip);
                }
                if (begin) {
                    mv.visitLdcInsn(buildSectionName(className, name, desc));
                    mv.visitMethodInsn(INVOKESTATIC, Constants.DEFAULT_TRACE_METHOD_BEAT_CLASS,
                            Constants.DEFAULT_TRACE_METHOD_BEAT_BEGIN, "(Ljava/lang/String;)V", false);
                } else {
                    mv.visitMethodInsn(INVOKESTATIC, Constants.DEFAULT_TRACE_METHOD_BEAT_CLASS,
                            Constants.DEFAULT_TRACE_METHOD_BEAT_END, "()V", false);
                }
                if (guardTraceApi) {
                    mv.visitLabel(skip);
                }
            }
        };
    }

    private static boolean containsUninitializedThis(Object[] values, int count) {
        for (int i = 0; i < count; i++) {
            if (Opcodes.UNINITIALIZED_THIS.equals(values[i])) {
                return true;
            }
        }
        return false;
    }

    private boolean shouldTraceMethod(int access, String name) {
        if ((access & Opcodes.ACC_ABSTRACT) != 0 || (access & Opcodes.ACC_NATIVE) != 0) {
            return false;
        }
        if ((access & Opcodes.ACC_BRIDGE) != 0) {
            return traceBridgeMethods;
        }
        if (!traceSyntheticMethods && (access & Opcodes.ACC_SYNTHETIC) != 0) {
            return false;
        }
        if (!traceConstructors && "<init>".equals(name)) {
            return false;
        }
        return traceClassInitializers || !"<clinit>".equals(name);
    }

    static String buildSectionName(String className, String methodName, String desc) {
        String safeClassName = className == null ? "" : className;
        String safeMethodName = methodName == null ? "" : methodName;
        String safeDesc = desc == null ? "" : desc;
        String readableName = safeClassName + "." + safeMethodName;
        String identity = readableName + safeDesc;
        String hashSuffix = "#" + Integer.toUnsignedString(identity.hashCode(), 36);
        int maxReadableLength = Constants.MAX_SECTION_NAME_LEN - hashSuffix.length();
        if (readableName.length() <= maxReadableLength) {
            return readableName + hashSuffix;
        }
        String methodSuffix = "." + safeMethodName;
        if (methodSuffix.length() < maxReadableLength) {
            int classNameLength = maxReadableLength - methodSuffix.length();
            return safePrefix(safeClassName, classNameLength) + methodSuffix + hashSuffix;
        }
        return safePrefix(safeMethodName, maxReadableLength) + hashSuffix;
    }

    private static String safePrefix(String value, int maxLength) {
        if (maxLength <= 0) {
            return "";
        }
        if (value.length() <= maxLength) {
            return value;
        }
        int endIndex = maxLength;
        if (endIndex > 0 && Character.isHighSurrogate(value.charAt(endIndex - 1))) {
            endIndex--;
        }
        return value.substring(0, endIndex);
    }
}
