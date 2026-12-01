package edu.phystech.jdbcdemo.serialization.bytecode;

import edu.phystech.jdbcdemo.serialization.Published;
import edu.phystech.jdbcdemo.serialization.Serializer;
import org.json.JSONObject;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import static org.objectweb.asm.Opcodes.*;

/**
 * Run-time code generator: builds a serializer class directly as JVM bytecode with ASM,
 * loads it into the JVM and instantiates it.
 * <p>
 * The generated class is the same thing as the hand-written {@code NaivePersonSerializer}
 * (or the one produced by the annotation processor), only it never existed as Java source.
 * Reflection is used once, while generating: afterwards {@link Serializer#serialize}
 * is a plain virtual call, with getters invoked directly, as if the code was written by hand.
 * This is how Jackson "afterburner"/"blackbird", Hibernate proxies, Mockito and Spring AOP work.
 * <p>
 * Use {@link #generateBytecode(Class)} to get the raw {@code .class} bytes
 * (e.g. to inspect them with {@code javap -c -p}).
 */
public final class AsmSerializerGenerator {

    private static final String SERIALIZER = Type.getInternalName(Serializer.class);
    private static final String JSON_OBJECT = Type.getInternalName(JSONObject.class);
    private static final String LOCAL_DATE = Type.getInternalName(LocalDate.class);
    private static final String DATE_TIME_FORMATTER = Type.getInternalName(DateTimeFormatter.class);

    private AsmSerializerGenerator() {
    }

    /**
     * Generates, loads and instantiates a serializer for the given class.
     */
    public static <T> Serializer<T> generate(Class<T> serializedClass) {
        byte[] bytecode = generateBytecode(serializedClass);
        try {
            // A hidden class (JDK 15+) is not discoverable by name and can be defined
            // any number of times; it belongs to the package of the lookup class.
            // Before JDK 15 one would subclass ClassLoader and call defineClass(...).
            Class<?> generated = MethodHandles.lookup()
                    .defineHiddenClass(bytecode, true)
                    .lookupClass();
            @SuppressWarnings("unchecked")
            Serializer<T> serializer = (Serializer<T>) generated.getDeclaredConstructor().newInstance();
            return serializer;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot load generated serializer", e);
        }
    }

    /**
     * Name of the generated class, e.g. {@code edu.phystech.jdbcdemo.serialization.bytecode.PersonAsmSerializer}.
     */
    public static String generatedClassName(Class<?> serializedClass) {
        return AsmSerializerGenerator.class.getPackageName() + "." + serializedClass.getSimpleName() + "AsmSerializer";
    }

    /**
     * Produces the bytes of a {@code .class} file equivalent to
     * <pre>{@code
     * public final class PersonAsmSerializer implements Serializer<Person> {
     *     public JSONObject serialize(Object o) {
     *         JSONObject result = new JSONObject();
     *         Person person = (Person) o;
     *         result.put("firstName", person.getFirstName());
     *         result.put("lastName", person.getLastName());
     *         result.put("birthDate", person.getBirthDate().format(DateTimeFormatter.ISO_LOCAL_DATE));
     *         return result;
     *     }
     * }
     * }</pre>
     */
    public static byte[] generateBytecode(Class<?> serializedClass) {
        String className = generatedClassName(serializedClass).replace('.', '/');
        String serializedInternalName = Type.getInternalName(serializedClass);

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, className,
                /* signature: */ "Ljava/lang/Object;L" + SERIALIZER + "<L" + serializedInternalName + ";>;",
                "java/lang/Object", new String[]{SERIALIZER});

        // public PersonAsmSerializer() { super(); }
        MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(ALOAD, 0);
        ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        // public JSONObject serialize(Object o) -- the erasure of Serializer<T>.serialize(T)
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "serialize",
                "(Ljava/lang/Object;)L" + JSON_OBJECT + ";", null, null);
        mv.visitCode();
        // local 0 = this, local 1 = o, local 2 = result, local 3 = typed object

        // JSONObject result = new JSONObject();
        mv.visitTypeInsn(NEW, JSON_OBJECT);
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESPECIAL, JSON_OBJECT, "<init>", "()V", false);
        mv.visitVarInsn(ASTORE, 2);

        // Person person = (Person) o;
        mv.visitVarInsn(ALOAD, 1);
        mv.visitTypeInsn(CHECKCAST, serializedInternalName);
        mv.visitVarInsn(ASTORE, 3);

        for (Field field : serializedClass.getDeclaredFields()) {
            if (!field.isAnnotationPresent(Published.class)) {
                continue;
            }
            Method getter = findGetter(serializedClass, field);

            // result.put("name", person.getName() [.format(ISO_LOCAL_DATE)]);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitLdcInsn(field.getName());
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(INVOKEVIRTUAL, serializedInternalName, getter.getName(),
                    Type.getMethodDescriptor(getter), false);
            if (field.getType() == LocalDate.class) {
                mv.visitFieldInsn(GETSTATIC, DATE_TIME_FORMATTER, "ISO_LOCAL_DATE",
                        "L" + DATE_TIME_FORMATTER + ";");
                mv.visitMethodInsn(INVOKEVIRTUAL, LOCAL_DATE, "format",
                        "(L" + DATE_TIME_FORMATTER + ";)Ljava/lang/String;", false);
            } else if (field.getType().isPrimitive()) {
                box(mv, field.getType());
            }
            mv.visitMethodInsn(INVOKEVIRTUAL, JSON_OBJECT, "put",
                    "(Ljava/lang/String;Ljava/lang/Object;)L" + JSON_OBJECT + ";", false);
            mv.visitInsn(POP); // put() returns this, we do not need it

        }

        // return result;
        mv.visitVarInsn(ALOAD, 2);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0); // computed by ASM thanks to COMPUTE_MAXS
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Method findGetter(Class<?> serializedClass, Field field) {
        String name = field.getName();
        String capitalized = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        String prefix = field.getType() == boolean.class ? "is" : "get";
        try {
            return serializedClass.getMethod(prefix + capitalized);
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException("No getter for field " + name + " in " + serializedClass, e);
        }
    }

    /** Emits a call like {@code Integer.valueOf(int)} for a primitive on the top of the stack. */
    private static void box(MethodVisitor mv, Class<?> primitive) {
        Type boxed = Type.getType(switch (primitive.getName()) {
            case "int" -> Integer.class;
            case "long" -> Long.class;
            case "double" -> Double.class;
            case "float" -> Float.class;
            case "boolean" -> Boolean.class;
            case "char" -> Character.class;
            case "short" -> Short.class;
            case "byte" -> Byte.class;
            default -> throw new IllegalArgumentException(primitive.getName());
        });
        mv.visitMethodInsn(INVOKESTATIC, boxed.getInternalName(), "valueOf",
                "(" + Type.getDescriptor(primitive) + ")" + boxed.getDescriptor(), false);
    }
}
