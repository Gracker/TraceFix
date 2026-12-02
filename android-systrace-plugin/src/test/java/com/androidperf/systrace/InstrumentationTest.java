package com.androidperf.systrace;

import android.os.Build;
import android.os.Trace;
import com.androidperf.systrace.tools.TraceBuildConfig;
import org.junit.Before;
import org.junit.Test;
import org.objectweb.asm.*;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

public class InstrumentationTest {
    public static class Fixture implements Comparable<Fixture> {
        public int compareTo(Fixture other) { return 42; }
        public static long nested(boolean fail) {
            try {
                return inner(fail);
            } catch (IllegalArgumentException caught) {
                return -1L;
            }
        }
        public static long inner(boolean fail) {
            if (fail) throw new IllegalArgumentException("fixture");
            return 123L;
        }
        public static long implicit(String text) { return text.length(); }
    }

    private Class<?> transform(ClassReader input, boolean bridge, boolean guard) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        input.accept(new TraceFixMethodTracer(ASM9, writer, true, true, false, bridge, guard),
                ClassReader.EXPAND_FRAMES);
        byte[] bytes = writer.toByteArray();
        return new ClassLoader(getClass().getClassLoader()) {
            Class<?> loadFixture() { return defineClass(null, bytes, 0, bytes.length); }
        }.loadFixture();
    }

    private Class<?> fixture(boolean bridge, boolean guard) throws Exception {
        try (var stream = Fixture.class.getResourceAsStream("InstrumentationTest$Fixture.class")) {
            return transform(new ClassReader(stream), bridge, guard);
        }
    }

    @Before public void resetTrace() {
        Trace.events.clear();
        Trace.openFailure = null;
        Trace.closeFailure = null;
        Build.VERSION.SDK_INT = 37;
    }

    @Test public void catchesAndImplicitThrowsHaveOneClosePerOpen() throws Exception {
        Class<?> target = fixture(false, false);
        var nested = target.getMethod("nested", boolean.class);
        for (boolean fail : new boolean[]{false, true}) {
            Trace.events.clear();
            assertEquals(fail ? -1L : 123L, nested.invoke(null, fail));
            assertEquals(4, Trace.events.size());
            assertTrue(Trace.events.get(0).contains(".nested#"));
            assertTrue(Trace.events.get(1).contains(".inner#"));
            assertEquals(List.of("end", "end"), Trace.events.subList(2, 4));
        }
        Trace.events.clear();
        var implicit = target.getMethod("implicit", String.class);
        assertTrue(assertThrows(InvocationTargetException.class,
                () -> implicit.invoke(null, (Object) null)).getCause() instanceof NullPointerException);
        assertEquals(2, Trace.events.size());
        assertEquals("end", Trace.events.get(1));
    }

    @Test public void closeFailureIsNotCaughtAndClosedAgain() throws Exception {
        var inner = fixture(false, false).getMethod("inner", boolean.class);
        Trace.closeFailure = new IllegalStateException();
        assertSame(Trace.closeFailure, assertThrows(InvocationTargetException.class,
                () -> inner.invoke(null, false)).getCause());
        assertEquals(2, Trace.events.size());
    }

    @Test public void runtimeGuardUsesTheTraceApiFrom18() throws Exception {
        var inner = fixture(false, true).getMethod("inner", boolean.class);
        Build.VERSION.SDK_INT = 17;
        assertEquals(123L, inner.invoke(null, false));
        assertThrows(InvocationTargetException.class, () -> inner.invoke(null, true));
        assertTrue(Trace.events.isEmpty());
        Build.VERSION.SDK_INT = 18;
        assertEquals(123L, inner.invoke(null, false));
        assertEquals(2, Trace.events.size());
    }

    @Test public void bridgeOptInWorksIndependentlyOfSyntheticMethods() throws Exception {
        for (boolean enabled : new boolean[]{false, true}) {
            Class<?> target = fixture(enabled, false);
            Object instance = target.getConstructor().newInstance();
            Trace.events.clear();
            assertEquals(42, target.getMethod("compareTo", Object.class).invoke(instance, instance));
            assertEquals(enabled ? 4 : 2, Trace.events.size());
        }
    }

    @Test public void alternateSuperCallsDoNotShareAnUninitializedHandler() throws Exception {
        // Both branches initialize this. The second branch's pre-super code is
        // physically after the first branch's body in the class file.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(V17, ACC_PUBLIC, "AlternateSuper", null, "java/lang/Object", null);
        MethodVisitor constructor = writer.visitMethod(ACC_PUBLIC, "<init>", "(Z)V", null, null);
        constructor.visitCode();
        Label alternate = new Label();
        constructor.visitVarInsn(ILOAD, 1);
        constructor.visitJumpInsn(IFEQ, alternate);
        for (int path = 0; path < 2; path++) {
            if (path == 1) constructor.visitLabel(alternate);
            constructor.visitVarInsn(ALOAD, 0);
            constructor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            constructor.visitInsn(RETURN);
        }
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
        writer.visitEnd();
        var ctor = transform(new ClassReader(writer.toByteArray()), false, false).getConstructor(boolean.class);
        ctor.newInstance(true);
        ctor.newInstance(false);
        assertEquals(4, Trace.events.size());
        assertEquals("end", Trace.events.get(1));
        assertEquals("end", Trace.events.get(3));

        Trace.events.clear();
        Trace.openFailure = new IllegalStateException();
        for (boolean path : new boolean[]{true, false}) {
            assertSame(Trace.openFailure, assertThrows(InvocationTargetException.class,
                    () -> ctor.newInstance(path)).getCause());
        }
        assertTrue(Trace.events.isEmpty());
    }

    @Test public void selectionRespectsFlavorsPrefixesAndGeneratedClasses() {
        TraceFixExtension extension = new TraceFixExtension();
        extension.includedBuildTypes = List.of(" DEBUG ");
        extension.excludedVariants = List.of("freeDebug");
        assertTrue(extension.isVariantEnabled("paidDebug", "debug"));
        assertFalse(extension.isVariantEnabled("freeDebug", "debug"));
        assertFalse(extension.isVariantEnabled("paidRelease", "release"));
        TraceBuildConfig filter = new TraceBuildConfig(List.of("com/app/"), List.of("com.app.skip."));
        assertTrue(filter.isNeedTraceClassName("com.app.Road"));
        assertFalse(filter.isNeedTraceClassName("com/app/R$layout"));
        assertFalse(filter.isNeedTraceClass("com/app/BuildConfig.class"));
        assertTrue(filter.isNeedTraceClass("Other.class"));
        assertFalse(filter.isNeedTraceClassName("com.app.skip.One"));
        assertFalse(filter.isNeedTraceClassName("com.apple.One"));
    }

    @Test public void sectionLabelsRespectUtf16AndDistinguishOverloads() {
        String name = "𠮷".repeat(100);
        String longLabel = TraceFixMethodTracer.buildSectionName(name, name, "(I)V");
        assertTrue(longLabel.length() <= 127);
        assertFalse(Character.isHighSurrogate(longLabel.charAt(longLabel.indexOf('#') - 1)));
        assertNotEquals(longLabel, TraceFixMethodTracer.buildSectionName(name, name, "(J)V"));
    }
}
