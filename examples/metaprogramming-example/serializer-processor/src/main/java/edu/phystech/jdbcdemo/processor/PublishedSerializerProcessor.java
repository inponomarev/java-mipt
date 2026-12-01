package edu.phystech.jdbcdemo.processor;

import com.squareup.javapoet.AnnotationSpec;
import com.squareup.javapoet.ClassName;
import com.squareup.javapoet.JavaFile;
import com.squareup.javapoet.MethodSpec;
import com.squareup.javapoet.ParameterizedTypeName;
import com.squareup.javapoet.TypeSpec;
import com.google.auto.service.AutoService;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Compile-time counterpart of the reflection-based {@code JsonSerializer}.
 * <p>
 * For every class that has at least one field annotated with {@code @Published}
 * it generates a {@code <ClassName>JsonSerializer} class in the same package,
 * which looks exactly like the hand-written {@code NaivePersonSerializer}:
 * no reflection at run time, everything is resolved by javac.
 * <p>
 * The generated sources appear in {@code target/generated-sources/annotations}.
 * <p>
 * Note that this module does not depend on the module that declares
 * {@code @Published}: the annotation and all the types used in the generated code
 * are referenced by their fully qualified names only.
 */
@AutoService(Processor.class) // generates META-INF/services/javax.annotation.processing.Processor at compile time
@SupportedAnnotationTypes(PublishedSerializerProcessor.PUBLISHED)
public class PublishedSerializerProcessor extends AbstractProcessor {

    static final String PUBLISHED = "edu.phystech.jdbcdemo.serialization.Published";

    private static final ClassName JSON_OBJECT = ClassName.get("org.json", "JSONObject");
    private static final ClassName SERIALIZER = ClassName.get("edu.phystech.jdbcdemo.serialization", "Serializer");
    private static final ClassName GENERATED = ClassName.get("javax.annotation.processing", "Generated");
    private static final String LOCAL_DATE = "java.time.LocalDate";

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        if (annotations.isEmpty()) {
            return false;
        }
        TypeElement published = processingEnv.getElementUtils().getTypeElement(PUBLISHED);

        // collect the classes that own @Published fields (LinkedHashSet keeps a stable order)
        Set<TypeElement> owners = new LinkedHashSet<>();
        for (Element field : roundEnv.getElementsAnnotatedWith(published)) {
            owners.add((TypeElement) field.getEnclosingElement());
        }

        for (TypeElement owner : owners) {
            try {
                generateSerializer(owner, published);
            } catch (IOException e) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
                        "Cannot generate serializer: " + e.getMessage(), owner);
            }
        }
        return true;
    }

    private void generateSerializer(TypeElement owner, TypeElement published) throws IOException {
        ClassName ownerName = ClassName.get(owner);
        String serializerSimpleName = owner.getSimpleName() + "JsonSerializer";

        processingEnv.getMessager().printMessage(Diagnostic.Kind.NOTE,
                "Generating " + ownerName.packageName() + "." + serializerSimpleName);

        MethodSpec.Builder serialize = MethodSpec.methodBuilder("serialize")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(JSON_OBJECT)
                .addParameter(ownerName, "object")
                .addStatement("$T result = new $T()", JSON_OBJECT, JSON_OBJECT);

        // fields come in declaration order, unlike Class.getDeclaredFields()
        for (VariableElement field : ElementFilter.fieldsIn(owner.getEnclosedElements())) {
            boolean isPublished = field.getAnnotationMirrors().stream()
                    .anyMatch(a -> a.getAnnotationType().asElement().equals(published));
            if (!isPublished) {
                continue;
            }
            String name = field.getSimpleName().toString();
            String getter = getterName(field);
            if (LOCAL_DATE.equals(field.asType().toString())) {
                serialize.addStatement("result.put($S, object.$N().format($T.ISO_LOCAL_DATE))",
                        name, getter, DateTimeFormatter.class);
            } else {
                serialize.addStatement("result.put($S, object.$N())", name, getter);
            }
        }
        serialize.addStatement("return result");

        TypeSpec serializerClass = TypeSpec.classBuilder(serializerSimpleName)
                .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
                .addAnnotation(AnnotationSpec.builder(GENERATED)
                        .addMember("value", "$S", getClass().getName())
                        .build())
                .addSuperinterface(ParameterizedTypeName.get(SERIALIZER, ownerName))
                .addJavadoc("Serializer for {@link $T}, generated at compile time from its {@code @Published} fields.\n",
                        ownerName)
                .addMethod(serialize.build())
                .build();

        JavaFile.builder(ownerName.packageName(), serializerClass)
                .build()
                .writeTo(processingEnv.getFiler());
    }

    /**
     * Bean-style getter name: {@code getFoo()}, or {@code isFoo()} for primitive booleans.
     * (The getters themselves are generated by Lombok, which runs in the same javac session.)
     */
    private static String getterName(VariableElement field) {
        String name = field.getSimpleName().toString();
        String capitalized = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        String prefix = field.asType().getKind() == TypeKind.BOOLEAN ? "is" : "get";
        return prefix + capitalized;
    }
}
