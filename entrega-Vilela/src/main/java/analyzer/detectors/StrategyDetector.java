package analyzer.detectors;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import analyzer.model.DetectionResult;

import java.util.*;
import java.util.stream.Collectors;

/*
 * Detector estrutural do padrão STRATEGY.
 *
 * (a) Elementos estruturais observados e por quê
 *  1. Todas as INTERFACES declaradas no conjunto de arquivos analisados
 *     ('allUnits', não apenas o arquivo atual), junto com a contagem de
 *     quantas classes concretas as implementam (via 'implements' na
 *     declaração da classe). Precisamos olhar o conjunto de arquivos, e não
 *     um único arquivo, porque em Java a interface e suas implementações
 *     frequentemente estão em arquivos separados.
 *  2. Dentre essas interfaces, selecionamos apenas as que têm 2 OU MAIS
 *     implementações concretas — é essa multiplicidade estrutural (não o
 *     nome da interface) que caracteriza a existência de "estratégias"
 *     alternativas e intercambiáveis.
 *  3. Um campo de instância (FieldDeclaration não-estático) em alguma outra
 *     classe ("contexto") cujo TIPO declarado é uma dessas interfaces com
 *     múltiplas implementações.
 *  4. Um método do contexto que contém uma chamada (MethodCallExpr) cujo
 *     escopo é exatamente esse campo — ou seja, o contexto DELEGA
 *     comportamento ao objeto injetado, em vez de implementar a lógica
 *     internamente.
 *
 * (b) Combinação que configura o padrão
 *   (1) existe uma interface I com >= 2 classes concretas que a implementam
 *   E (2) existe uma classe C (contexto, C != implementações de I) com um
 *         campo de instância do tipo I
 *   E (3) algum método de C invoca um método através desse campo (delegação)
 *   => STRATEGY, com I sendo a "família de estratégias" e C o "contexto".
 *
 * Nenhuma dessas condições depende do nome da interface, do campo ou do
 * método invocado — apenas de: (i) contagem de implementações de um tipo,
 * (ii) correspondência estrutural entre o tipo do campo e o tipo da
 * interface, e (iii) delegação via escopo de chamada de método.
 */
public class StrategyDetector implements PatternDetector {

    private static final int MIN_IMPLEMENTATIONS = 2;

    @Override
    public String getPatternName() {
        return "Strategy";
    }

    @Override
    public List<DetectionResult> detect(CompilationUnit target, List<CompilationUnit> allUnits) {
        List<DetectionResult> results = new ArrayList<>();

        // 1 e 2: mapa interface -> implementações concretas, calculado sobre todo o conjunto de arquivos
        Map<String, List<String>> interfaceImplementations = buildInterfaceImplementationMap(allUnits);
        Set<String> multiImplementedInterfaces = interfaceImplementations.entrySet().stream()
                .filter(e -> e.getValue().size() >= MIN_IMPLEMENTATIONS)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());

        if (multiImplementedInterfaces.isEmpty()) return results;

        for (ClassOrInterfaceDeclaration clazz : target.findAll(ClassOrInterfaceDeclaration.class)) {
            if (clazz.isInterface()) continue;

            for (FieldDeclaration field : clazz.getFields()) {
                if (field.isStatic()) continue; // Strategy é sobre estado de instância, não compartilhado
                String fieldTypeName = simpleName(field.getElementType().asString());
                if (!multiImplementedInterfaces.contains(fieldTypeName)) continue;

                for (VariableDeclarator var : field.getVariables()) {
                    String fieldId = var.getNameAsString();

                    for (MethodDeclaration method : clazz.getMethods()) {
                        if (method.getBody().isEmpty()) continue;
                        Optional<MethodCallExpr> delegatingCall = method.getBody().get()
                                .findAll(MethodCallExpr.class).stream()
                                .filter(call -> call.getScope().isPresent()
                                        && call.getScope().get().isNameExpr()
                                        && call.getScope().get().asNameExpr().getNameAsString().equals(fieldId))
                                .findFirst();

                        if (delegatingCall.isPresent()) {
                            results.add(buildResult(clazz, field, var, fieldTypeName,
                                    interfaceImplementations.get(fieldTypeName), method, delegatingCall.get()));
                        }
                    }
                }
            }
        }
        return results;
    }

    private Map<String, List<String>> buildInterfaceImplementationMap(List<CompilationUnit> allUnits) {
        Set<String> interfaceNames = new HashSet<>();
        for (CompilationUnit cu : allUnits) {
            cu.findAll(ClassOrInterfaceDeclaration.class).stream()
                    .filter(ClassOrInterfaceDeclaration::isInterface)
                    .forEach(i -> interfaceNames.add(i.getNameAsString()));
        }

        Map<String, List<String>> map = new HashMap<>();
        for (CompilationUnit cu : allUnits) {
            for (ClassOrInterfaceDeclaration clazz : cu.findAll(ClassOrInterfaceDeclaration.class)) {
                if (clazz.isInterface()) continue;
                for (ClassOrInterfaceType implemented : clazz.getImplementedTypes()) {
                    String implName = implemented.getNameAsString();
                    if (interfaceNames.contains(implName)) {
                        map.computeIfAbsent(implName, k -> new ArrayList<>()).add(clazz.getNameAsString());
                    }
                }
            }
        }
        return map;
    }

    private String simpleName(String typeName) {
        int idx = typeName.lastIndexOf('.');
        return idx >= 0 ? typeName.substring(idx + 1) : typeName;
    }

    private DetectionResult buildResult(ClassOrInterfaceDeclaration clazz, FieldDeclaration field, VariableDeclarator var,
                                         String interfaceName, List<String> implementations,
                                         MethodDeclaration method, MethodCallExpr delegatingCall) {
        String className = clazz.getNameAsString();

        String elements = String.format(
                "Classe contexto '%s'; campo de instância '%s %s' (linha %d) do tipo interface '%s', que possui %d " +
                "implementações concretas (%s); método '%s()' (linha %d) delega para '%s.%s()' (linha %d).",
                className, interfaceName, var.getNameAsString(), field.getBegin().map(p -> p.line).orElse(-1),
                interfaceName, implementations.size(), String.join(", ", implementations),
                method.getNameAsString(), method.getBegin().map(p -> p.line).orElse(-1),
                var.getNameAsString(), delegatingCall.getNameAsString(), delegatingCall.getBegin().map(p -> p.line).orElse(-1)
        );

        String advantage = String.format(
                "'%s' pode alternar em tempo de execução entre as %d implementações de '%s' (%s) sem alterar o " +
                "código de '%s()', permitindo adicionar novas estratégias sem modificar '%s'.",
                className, implementations.size(), interfaceName, String.join(", ", implementations),
                method.getNameAsString(), className
        );

        String risk = String.format(
                "'%s' passa a depender totalmente do contrato de '%s'; qualquer alteração na assinatura de " +
                "'%s.%s()' exige revisão de todas as %d implementações (%s), e o cliente que instancia '%s' precisa " +
                "conhecer qual implementação concreta injetar em '%s'.",
                className, interfaceName, interfaceName, delegatingCall.getNameAsString(), implementations.size(),
                String.join(", ", implementations), className, var.getNameAsString()
        );

        return new DetectionResult(getPatternName(), elements, advantage, risk);
    }
}
