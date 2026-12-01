package edu.phystech.jdbcdemo.serialization;

import edu.phystech.jdbcdemo.domain.Person;
import edu.phystech.jdbcdemo.serialization.bytecode.AsmSerializerGenerator;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.util.CheckClassAdapter;
import org.objectweb.asm.util.TraceClassVisitor;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The serializer class here is produced at run time, directly as JVM bytecode,
 * and never exists as Java source.
 */
class AsmPersonSerializerTest {

    @Test
    void personIsSerialized() {
        Person p = new Person("Ivan", "Ivanov", LocalDate.of(1997, 11, 2));
        Serializer<Person> serializer = AsmSerializerGenerator.generate(Person.class);
        System.out.println("Generated class: " + serializer.getClass().getName()
                + " (hidden: " + serializer.getClass().isHidden() + ")");
        JSONObject json = serializer.serialize(p);
        System.out.println(json);
        assertEquals("Ivan", json.get("firstName"));
        assertEquals("Ivanov", json.get("lastName"));
        assertEquals("1997-11-02", json.get("birthDate"));
    }

    @Test
    void generatedBytecodeIsValidAndReadable() throws IOException {
        byte[] bytecode = AsmSerializerGenerator.generateBytecode(Person.class);

        // the bytecode verifier of ASM: fails on an invalid class instead of a VerifyError at load time
        CheckClassAdapter.verify(new ClassReader(bytecode), false, new PrintWriter(System.err));

        // disassembled listing, like `javap -c -p`
        new ClassReader(bytecode).accept(new TraceClassVisitor(new PrintWriter(System.out)), 0);

        // save the class file, so that it can be inspected with javap or opened in an IDE
        Path classFile = Path.of("target", "asm-generated",
                AsmSerializerGenerator.generatedClassName(Person.class).replace('.', '/') + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, bytecode);
        assertTrue(Files.size(classFile) > 0);
        System.out.println("Saved to " + classFile.toAbsolutePath() + " -- try: javap -c -p " + classFile);
    }
}
