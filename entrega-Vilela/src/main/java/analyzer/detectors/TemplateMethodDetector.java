package analyzer.detectors;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import analyzer.model.DetectionResult;

import java.util.*;
import java.util.stream.Collectors;

/*
 * Detector estrutural do padrão TEMPLATE METHOD.
 *
 * (a) Elementos estruturais observados e por quê
 *  1. A classe precisa ser ABSTRACT — é o único mecanismo estrutural em Java
 *     que impede a instanciação direta de uma classe que expõe métodos
 *     abstratos, condição necessária para o papel de "classe template".
 *  2. Métodos ABSTRATOS declarados diretamente nessa classe (sem corpo) —
 *     representam os "passos variáveis" do algoritmo que subclasses deverão
 *     implementar.
 *  3. Métodos CONCRETOS (com corpo) declarados na mesma classe — candidatos a
 *     "template method", isto é, o método que define o esqueleto do
 *     algoritmo.
 *  4. Dentro do corpo de cada método concreto, procuramos chamadas
 *     (MethodCallExpr) SEM escopo explícito ou com escopo "this" — ou seja,
 *     chamadas ao próprio objeto — cujo nome/aridade correspondam a algum dos
 *     métodos abstratos do item 2. Isso identifica estruturalmente que o
 *     método concreto ORQUESTRA passos abstratos, sem depender de como esses
 *     métodos foram nomeados.
 *
 * (b) Combinação que configura o padrão
 *   (1) classe abstrata
 *   E (2) existe >= 2 métodos abstratos declarados na classe
 *   E (3) existe >= 1 método concreto (com corpo) na mesma classe
 *   E (4) esse método concreto invoca, via "this" implícito ou explícito,
 *         pelo menos 2 dos métodos abstratos do item (2)
 *   => TEMPLATE METHOD, com o método concreto identificado como o
 *      "template method" propriamente dito.
 *
 * O limiar de 2 chamadas a métodos abstratos evita falso-positivo trivial de
 * um método concreto que apenas delega uma única vez para um método abstrato
 * (o que seria mais próximo de um simples Factory Method ou de polimorfismo
 * comum, não de um "esqueleto de algoritmo" característico do Template Method).
 */
public class TemplateMethodDetector implements PatternDetector {

    private static final int MIN_ABSTRACT_CALLS = 2;

    @Override
    public String getPatternName() {
        return "Template Method";
    }

    @Override
    public List<DetectionResult> detect(CompilationUnit target, List<CompilationUnit> allUnits) {
        List<DetectionResult> results = new ArrayList<>();

        for (ClassOrInterfaceDeclaration clazz : target.findAll(ClassOrInterfaceDeclaration.class)) {
            if (clazz.isInterface()) continue;
            if (!clazz.hasModifier(Modifier.Keyword.ABSTRACT)) continue;

            List<MethodDeclaration> abstractMethods = clazz.getMethods().stream()
                    .filter(m -> m.getBody().isEmpty())
                    .collect(Collectors.toList());
            if (abstractMethods.size() < MIN_ABSTRACT_CALLS) continue;

            List<MethodDeclaration> concreteMethods = clazz.getMethods().stream()
                    .filter(m -> m.getBody().isPresent())
                    .collect(Collectors.toList());

            for (MethodDeclaration template : concreteMethods) {
                Set<MethodDeclaration> invokedAbstracts = new LinkedHashSet<>();

                for (MethodCallExpr call : template.getBody().get().findAll(MethodCallExpr.class)) {
                    // apenas chamadas sem escopo explícito (this implícito) ou com escopo "this"
                    boolean implicitOrThisScope = call.getScope().isEmpty()
                            || call.getScope().get().isThisExpr();
                    if (!implicitOrThisScope) continue;

                    for (MethodDeclaration abs : abstractMethods) {
                        if (abs.getNameAsString().equals(call.getNameAsString())
                                && abs.getParameters().size() == call.getArguments().size()) {
                            invokedAbstracts.add(abs);
                        }
                    }
                }

                if (invokedAbstracts.size() >= MIN_ABSTRACT_CALLS) {
                    results.add(buildResult(clazz, template, invokedAbstracts));
                }
            }
        }
        return results;
    }

    private DetectionResult buildResult(ClassOrInterfaceDeclaration clazz, MethodDeclaration template,
                                         Set<MethodDeclaration> invokedAbstracts) {
        String className = clazz.getNameAsString();
        String templateName = template.getNameAsString();

        String abstractList = invokedAbstracts.stream()
                .map(m -> "'" + m.getNameAsString() + "()' (linha " + m.getBegin().map(p -> p.line).orElse(-1) + ")")
                .collect(Collectors.joining(", "));

        String elements = String.format(
                "Classe abstrata '%s'; método concreto '%s()' (linha %d) que invoca, via this implícito, os métodos " +
                "abstratos: %s.",
                className, templateName, template.getBegin().map(p -> p.line).orElse(-1), abstractList
        );

        String advantage = String.format(
                "'%s()' fixa o esqueleto do algoritmo em '%s' uma única vez, permitindo que subclasses reaproveitem " +
                "essa orquestração implementando apenas os passos variáveis (%s) sem duplicar a lógica de controle.",
                templateName, className,
                invokedAbstracts.stream().map(m -> m.getNameAsString() + "()").collect(Collectors.joining(", "))
        );

        String risk = String.format(
                "Subclasses de '%s' ficam fortemente acopladas à sequência definida em '%s()'; se essa ordem de " +
                "chamadas precisar mudar, todas as implementações de %s podem precisar ser revisadas, e o número " +
                "de passos abstratos (%d) tende a crescer a complexidade de qualquer nova subclasse.",
                className, templateName,
                invokedAbstracts.stream().map(m -> "'" + m.getNameAsString() + "()'").collect(Collectors.joining(", ")),
                invokedAbstracts.size()
        );

        return new DetectionResult(getPatternName(), elements, advantage, risk);
    }
}
