package org.yanbwe.modularshoot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.yanbwe.modularshoot.api.ModularShootAPI;

/**
 * WP-02 architecture guard: the facade only exposes API types, the api source set is independent from the implementation output, and internal framework code does not call the outward facade.
 *
 * <p>Bytecode references are read through the maintained ASM {@link ClassReader} and its visitors; the guard never decodes class-file headers or constant-pool entries by hand. The source gate below keeps that rule in force for every JUnit and GameTest source file.</p>
 */
class ModularShootAPIBoundaryTest {

    private static final Path ROOT = Paths.get("").toAbsolutePath().normalize();
    private static final Path API_SRC = ROOT.resolve("src/api/java/org/yanbwe/modularshoot/api");
    private static final Path API_CLASSES = ROOT.resolve("build/classes/java/api");
    private static final Path MAIN_CLASSES = ROOT.resolve("build/classes/java/main");
    private static final Path RUNTIME_SERVICE_FILE = ROOT.resolve("src/main/resources/META-INF/services/org.yanbwe.modularshoot.api.ApiRuntime");
    private static final String FACADE = "org/yanbwe/modularshoot/api/ModularShootAPI";

    /** Markers are assembled at runtime so this guard does not flag its own source text. */
    private static final List<String> HAND_WRITTEN_CLASS_PARSING_MARKERS = List.of(
            String.join("", "CAFE", "BABE"),
            String.join("", "Data", "InputStream"),
            String.join("", "CONSTANT_", "Class"),
            String.join("", "CONSTANT_", "Utf8"),
            String.join(" ", "Unexpected", "constant", "pool", "tag"),
            String.join("", "readUnsigned", "Short"),
            String.join("", "readUnsigned", "Byte"));

    @Test
    void apiSourceSetExistsAndFacadeLivesThere() {
        assertTrue(Files.isDirectory(API_SRC), "the api source set must own the facade package: " + API_SRC);
        assertTrue(Files.isRegularFile(API_SRC.resolve("ModularShootAPI.java")),
                "the facade source must live in the api source set: " + API_SRC.resolve("ModularShootAPI.java"));
        assertTrue(Files.isRegularFile(RUNTIME_SERVICE_FILE),
                "the api runtime service descriptor must remain a regular file: " + RUNTIME_SERVICE_FILE);
    }

    @Test
    void facadePublicSignaturesOnlyUseApiJdkAndMinecraftTypes() {
        Set<String> apiClasses = apiClassNames();
        List<String> violations = new ArrayList<>();
        int methods = 0;
        for (Method method : ModularShootAPI.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            methods++;
            checkType(method.getGenericReturnType(), apiClasses, method.getName(), violations);
            for (Type parameter : method.getGenericParameterTypes()) {
                checkType(parameter, apiClasses, method.getName(), violations);
            }
        }
        assertTrue(methods > 40, "expected the facade to expose its public API surface, found only " + methods + " methods");
        assertTrue(violations.isEmpty(), "facade leaks implementation types: " + violations);
    }

    @Test
    void apiClassesDoNotDependOnMainOutput() throws IOException {
        Set<String> apiClasses = apiClassNames();
        List<String> violations = new ArrayList<>();
        for (Path file : classFiles(API_CLASSES)) {
            String relative = API_CLASSES.relativize(file).toString().replace('\\', '/');
            for (String reference : classReferences(file)) {
                if (reference.startsWith("org/yanbwe/modularshoot/") && !apiClasses.contains(reference)) {
                    violations.add(relative + " -> " + reference);
                }
            }
        }
        assertTrue(violations.isEmpty(), "api classes must not depend on the main output: " + violations);
    }

    @Test
    void internalFrameworkCodeDoesNotCallTheFacade() throws IOException {
        List<String> internal = new ArrayList<>();
        List<String> violations = new ArrayList<>();
        for (Path file : classFiles(MAIN_CLASSES)) {
            String relative = MAIN_CLASSES.relativize(file).toString().replace('\\', '/');
            if (relative.contains("/client/") || relative.startsWith("client/")
                    || relative.contains("/command/") || relative.startsWith("command/")
                    || relative.startsWith("org/yanbwe/modularshoot/apiimpl/")) {
                continue;
            }
            internal.add(relative);
            if (classReferences(file).contains(FACADE)) {
                violations.add(relative);
            }
        }
        assertFalse(internal.isEmpty(), "expected to scan internal framework classes under " + MAIN_CLASSES + ", found none");
        assertTrue(violations.isEmpty(), "internal framework code must not call ModularShootAPI: " + violations);
    }

    @Test
    void testSourcesDoNotDecodeClassFilesByHand() throws IOException {
        List<String> violations = new ArrayList<>();
        int scanned = 0;
        for (Path root : List.of(ROOT.resolve("src/test/java"), ROOT.resolve("src/gametest/java"))) {
            assertTrue(Files.isDirectory(root), "test source root must exist: " + root);
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path file : paths.filter(path -> path.toString().endsWith(".java")).toList()) {
                    scanned++;
                    String source = Files.readString(file, StandardCharsets.UTF_8).toUpperCase(Locale.ROOT);
                    for (String marker : HAND_WRITTEN_CLASS_PARSING_MARKERS) {
                        if (source.contains(marker.toUpperCase(Locale.ROOT))) {
                            violations.add(ROOT.relativize(file).toString().replace('\\', '/') + " contains " + marker);
                        }
                    }
                }
            }
        }
        assertTrue(scanned > 100, "expected to scan the full JUnit and GameTest source trees, scanned only " + scanned);
        assertTrue(violations.isEmpty(), "test sources must use a maintained bytecode reader or public reflection instead of decoding class files by hand: " + violations);
    }

    private static Set<String> apiClassNames() {
        Set<String> names = new HashSet<>();
        for (Path file : classFiles(API_CLASSES)) {
            names.add(API_CLASSES.relativize(file).toString().replace('\\', '/').replaceFirst("\\.class$", ""));
        }
        assertTrue(names.size() > 20, "expected compiled api classes under " + API_CLASSES + ", found " + names.size());
        return names;
    }

    private static List<Path> classFiles(Path root) {
        assertTrue(Files.isDirectory(root), "compiled class directory must exist: " + root);
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(path -> path.toString().endsWith(".class")).toList();
        } catch (IOException e) {
            throw new IllegalStateException("cannot list compiled classes under " + root, e);
        }
    }

    private static void checkType(Type type, Set<String> apiClasses, String method, List<String> violations) {
        if (type instanceof Class<?> cls) {
            while (cls.isArray()) {
                cls = cls.getComponentType();
            }
            if (cls.isPrimitive()) {
                return;
            }
            String name = cls.getName();
            if (name.startsWith("java.") || name.startsWith("javax.")) {
                return;
            }
            if (name.startsWith("net.minecraft.") || name.startsWith("com.mojang.")
                    || name.startsWith("net.neoforged.") || name.startsWith("org.jetbrains.")) {
                return;
            }
            if (!apiClasses.contains(name.replace('.', '/'))) {
                violations.add(method + " -> " + name);
            }
            return;
        }
        if (type instanceof ParameterizedType parameterized) {
            checkType(parameterized.getRawType(), apiClasses, method, violations);
            for (Type argument : parameterized.getActualTypeArguments()) {
                checkType(argument, apiClasses, method, violations);
            }
            return;
        }
        if (type instanceof WildcardType wildcard) {
            for (Type bound : wildcard.getUpperBounds()) {
                checkType(bound, apiClasses, method, violations);
            }
            for (Type bound : wildcard.getLowerBounds()) {
                checkType(bound, apiClasses, method, violations);
            }
            return;
        }
        if (type instanceof GenericArrayType array) {
            checkType(array.getGenericComponentType(), apiClasses, method, violations);
            return;
        }
        if (type instanceof TypeVariable<?> variable) {
            for (Type bound : variable.getBounds()) {
                checkType(bound, apiClasses, method, violations);
            }
            return;
        }
        assertNotNull(type, "facade method " + method + " has a null generic type");
        violations.add(method + " -> unresolved generic type " + type.getTypeName());
    }

    /** Reads every type referenced by a compiled class through ASM's maintained class-file reader. */
    private static Set<String> classReferences(Path file) throws IOException {
        Set<String> references = new HashSet<>();
        ClassReader reader = new ClassReader(Files.readAllBytes(file));
        reader.accept(new ReferenceCollector(references), 0);
        return references;
    }

    private static final class ReferenceCollector extends ClassVisitor {
        private final Set<String> references;

        ReferenceCollector(Set<String> references) {
            super(Opcodes.ASM9);
            this.references = references;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            addInternalName(references, name);
            addClassSignature(references, signature);
            addInternalName(references, superName);
            if (interfaces != null) {
                for (String iface : interfaces) {
                    addInternalName(references, iface);
                }
            }
        }

        @Override
        public void visitOuterClass(String owner, String name, String descriptor) {
            addInternalName(references, owner);
            addDescriptor(references, descriptor);
        }

        @Override
        public void visitNestHost(String nestHost) {
            addInternalName(references, nestHost);
        }

        @Override
        public void visitNestMember(String nestMember) {
            addInternalName(references, nestMember);
        }

        @Override
        public void visitPermittedSubclass(String permittedSubclass) {
            addInternalName(references, permittedSubclass);
        }

        @Override
        public void visitInnerClass(String name, String outerName, String innerName, int access) {
            addInternalName(references, name);
            addInternalName(references, outerName);
        }

        @Override
        public RecordComponentVisitor visitRecordComponent(String name, String descriptor, String signature) {
            addDescriptor(references, descriptor);
            addTypeSignature(references, signature);
            return null;
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
            addDescriptor(references, descriptor);
            addTypeSignature(references, signature);
            return null;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            addDescriptor(references, descriptor);
            addMethodSignature(references, signature);
            if (exceptions != null) {
                for (String exception : exceptions) {
                    addInternalName(references, exception);
                }
            }
            return new MethodReferenceCollector(references);
        }
    }

    private static final class MethodReferenceCollector extends MethodVisitor {
        private final Set<String> references;

        MethodReferenceCollector(Set<String> references) {
            super(Opcodes.ASM9);
            this.references = references;
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            addInternalName(references, type);
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
            addInternalName(references, owner);
            addDescriptor(references, descriptor);
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
            addInternalName(references, owner);
            addDescriptor(references, descriptor);
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrapMethodHandle, Object... bootstrapMethodArguments) {
            addDescriptor(references, descriptor);
            addConstant(references, bootstrapMethodHandle);
            for (Object argument : bootstrapMethodArguments) {
                addConstant(references, argument);
            }
        }

        @Override
        public void visitLdcInsn(Object value) {
            addConstant(references, value);
        }

        @Override
        public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
            addDescriptor(references, descriptor);
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
            addInternalName(references, type);
        }

        @Override
        public void visitLocalVariable(String name, String descriptor, String signature, Label start, Label end, int index) {
            addDescriptor(references, descriptor);
            addTypeSignature(references, signature);
        }

        @Override
        public void visitFrame(int type, int numLocal, Object[] local, int numStack, Object[] stack) {
            addFrameTypes(references, local);
            addFrameTypes(references, stack);
        }
    }

    private static void addFrameTypes(Set<String> references, Object[] types) {
        if (types == null) {
            return;
        }
        for (Object type : types) {
            if (type instanceof String internalName) {
                addInternalName(references, internalName);
            }
        }
    }

    private static void addInternalName(Set<String> references, String name) {
        if (name == null) {
            return;
        }
        if (name.startsWith("[")) {
            addType(references, org.objectweb.asm.Type.getType(name));
            return;
        }
        references.add(name);
    }

    private static void addDescriptor(Set<String> references, String descriptor) {
        if (descriptor != null) {
            addType(references, org.objectweb.asm.Type.getType(descriptor));
        }
    }

    private static void addType(Set<String> references, org.objectweb.asm.Type type) {
        switch (type.getSort()) {
            case org.objectweb.asm.Type.ARRAY -> addType(references, type.getElementType());
            case org.objectweb.asm.Type.OBJECT -> addInternalName(references, type.getInternalName());
            case org.objectweb.asm.Type.METHOD -> {
                addType(references, type.getReturnType());
                for (org.objectweb.asm.Type argument : type.getArgumentTypes()) {
                    addType(references, argument);
                }
            }
            default -> {
            }
        }
    }

    private static void addConstant(Set<String> references, Object value) {
        if (value instanceof org.objectweb.asm.Type type) {
            addType(references, type);
        } else if (value instanceof Handle handle) {
            addInternalName(references, handle.getOwner());
            addDescriptor(references, handle.getDesc());
        } else if (value instanceof ConstantDynamic dynamic) {
            addDescriptor(references, dynamic.getDescriptor());
            addConstant(references, dynamic.getBootstrapMethod());
            for (int i = 0; i < dynamic.getBootstrapMethodArgumentCount(); i++) {
                addConstant(references, dynamic.getBootstrapMethodArgument(i));
            }
        }
    }

    private static void addClassSignature(Set<String> references, String signature) {
        if (signature != null) {
            new SignatureReader(signature).accept(new SignatureReferenceCollector(references));
        }
    }

    private static void addMethodSignature(Set<String> references, String signature) {
        if (signature != null) {
            new SignatureReader(signature).accept(new SignatureReferenceCollector(references));
        }
    }

    private static void addTypeSignature(Set<String> references, String signature) {
        if (signature != null) {
            new SignatureReader(signature).acceptType(new SignatureReferenceCollector(references));
        }
    }

    private static final class SignatureReferenceCollector extends SignatureVisitor {
        private final Set<String> references;

        SignatureReferenceCollector(Set<String> references) {
            super(Opcodes.ASM9);
            this.references = references;
        }

        @Override
        public void visitClassType(String name) {
            addInternalName(references, name);
        }
    }
}
