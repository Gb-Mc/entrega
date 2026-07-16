package analyzer.detectors;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.body.*;
import com.github.javaparser.ast.expr.*;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.type.Type;
import analyzer.model.DetectionResult;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Detector estrutural do padrão SINGLETON.
 *
 * (a) Elementos estruturais observados e por quê
 *  1. Todos os construtores declarados na classe possuem modificador PRIVATE.
 *     -> É o único jeito estrutural de garantir que a classe não pode ser
 *        instanciada de fora (impedimento estrutural, não convenção de nome).
 *  2. Existe um campo (FieldDeclaration) STATIC cujo TIPO declarado é
 *     estruturalmente idêntico ao tipo da própria classe (auto-referência de
 *     tipo). Comparamos o tipo do campo ao nome da classe que o contém — isto
 *     é uma checagem de identidade de TIPO, não uma checagem de nome de
 *     variável.
 *  3. Existe um método STATIC e PUBLIC cujo tipo de retorno é, novamente,
 *     estruturalmente idêntico ao tipo da própria classe.
 *  4. O corpo desse método referencia (via return direto, ou via atribuição
 *     seguida de return / inicialização preguiçosa) exatamente o campo estático
 *     encontrado no item 2 — a ligação é feita comparando o identificador usado
 *     no corpo do método com o identificador declarado no campo (correferência
 *     estrutural dentro do mesmo escopo), nunca comparando com um nome fixo
 *     como "instance" ou "getInstance".
 *
 * (b) Combinação que configura o padrão
 *   (1) todos os construtores explícitos são private
 *   E (2) existe >= 1 campo static do mesmo tipo da classe
 *   E (3) existe >= 1 método static public que retorna o mesmo tipo da classe
 *   E (4) esse método manipula/retorna o campo do item (2)
 *   => SINGLETON.
 *
 * Nenhuma dessas quatro condições depende do nome da classe, do método ou do
 * campo — apenas de modificadores, tipos e da estrutura do corpo do método.
 */
public class SingletonDetector implements PatternDetector {

    @Override
    public String getPatternName() {
        return "Singleton";
    }

    @Override
    public List<DetectionResult> detect(CompilationUnit target, List<CompilationUnit> allUnits) {
        List<DetectionResult> results = new ArrayList<>();

        for (ClassOrInstantiableDeclarationHolder holder : findClasses(target)) {
            ClassOrInterfaceDeclaration clazz = holder.clazz;
            if (clazz.isInterface()) continue;

            String className = clazz.getNameAsString();

            // (1) Todos os construtores explícitos precisam ser privados
            List<ConstructorDeclaration> constructors = clazz.getConstructors();
            if (constructors.isEmpty()) continue; // sem construtor explícito privado -> não é candidato
            boolean allPrivate = constructors.stream().allMatch(c -> c.hasModifier(Modifier.Keyword.PRIVATE));
            if (!allPrivate) continue;

            // (2) Campo static cujo tipo é o próprio tipo da classe
            List<FieldDeclaration> ownTypeStaticFields = clazz.getFields().stream()
                    .filter(f -> f.hasModifier(Modifier.Keyword.STATIC))
                    .filter(f -> typeMatchesClass(f.getElementType(), className))
                    .collect(Collectors.toList());
            if (ownTypeStaticFields.isEmpty()) continue;

            // (3) Método static public que retorna o próprio tipo da classe
            List<MethodDeclaration> factoryMethods = clazz.getMethods().stream()
                    .filter(m -> m.hasModifier(Modifier.Keyword.STATIC))
                    .filter(m -> m.hasModifier(Modifier.Keyword.PUBLIC))
                    .filter(m -> typeMatchesClass(m.getType(), className))
                    .collect(Collectors.toList());
            if (factoryMethods.isEmpty()) continue;

            // (4) O método precisa referenciar de fato o campo estático (correferência estrutural)
            for (FieldDeclaration fieldDecl : ownTypeStaticFields) {
                for (VariableDeclarator var : fieldDecl.getVariables()) {
                    String fieldId = var.getNameAsString();
                    for (MethodDeclaration method : factoryMethods) {
                        if (referencesIdentifier(method, fieldId)) {
                            results.add(buildResult(clazz, constructors.get(0), fieldDecl, var, method));
                        }
                    }
                }
            }
        }
        return results;
    }

    // Compara estruturalmente o tipo informado com o nome simples da classe que o contém. 
    private boolean typeMatchesClass(Type type, String className) {
        String typeName = type.asString();
        // remove qualificação de pacote eventual, mantendo apenas o nome simples do tipo
        int idx = typeName.lastIndexOf('.');
        if (idx >= 0) typeName = typeName.substring(idx + 1);
        return typeName.equals(className);
    }

    // Verifica se o corpo do método contém uma referência (NameExpr) ao identificador informado. 
    private boolean referencesIdentifier(MethodDeclaration method, String identifier) {
        if (method.getBody().isEmpty()) return false;
        boolean inReturn = method.getBody().get().findAll(ReturnStmt.class).stream()
                .flatMap(r -> r.getExpression().stream())
                .anyMatch(expr -> expressionReferences(expr, identifier));
        boolean inAssignment = method.getBody().get().findAll(AssignExpr.class).stream()
                .anyMatch(assign -> expressionReferences(assign.getTarget(), identifier));
        return inReturn || inAssignment;
    }

    private boolean expressionReferences(Expression expr, String identifier) {
        if (expr.isNameExpr()) {
            return expr.asNameExpr().getNameAsString().equals(identifier);
        }
        if (expr.isFieldAccessExpr()) {
            return expr.asFieldAccessExpr().getNameAsString().equals(identifier);
        }
        return false;
    }

    private DetectionResult buildResult(ClassOrInterfaceDeclaration clazz, ConstructorDeclaration ctor,
                                         FieldDeclaration fieldDecl, VariableDeclarator var, MethodDeclaration method) {
        String className = clazz.getNameAsString();

        String elements = String.format(
                "Construtor privado '%s' (linha %d); campo estático '%s %s' do próprio tipo (linha %d); " +
                "método estático público '%s()' retornando %s (linha %d) que referencia o campo citado.",
                ctor.getSignature(), ctor.getBegin().map(p -> p.line).orElse(-1),
                fieldDecl.getElementType().asString(), var.getNameAsString(), fieldDecl.getBegin().map(p -> p.line).orElse(-1),
                method.getNameAsString(), method.getType().asString(), method.getBegin().map(p -> p.line).orElse(-1)
        );

        String advantage = String.format(
                "Em '%s', o acesso à única instância fica centralizado em '%s()', evitando que múltiplas partes do " +
                "sistema criem cópias divergentes de estado compartilhado por '%s'.",
                className, method.getNameAsString(), var.getNameAsString()
        );

        String risk = String.format(
                "O campo estático '%s' em '%s' introduz estado global mutável compartilhado por toda a aplicação, " +
                "o que dificulta testes unitários isolados de '%s' e pode mascarar acoplamento oculto entre " +
                "componentes que dependem de '%s()'.",
                var.getNameAsString(), className, className, method.getNameAsString()
        );

        return new DetectionResult(getPatternName(), elements, advantage, risk);
    }

    // Estrutura auxiliar simples para futura extensão (classes aninhadas, etc.)
    private List<ClassOrInstantiableDeclarationHolder> findClasses(CompilationUnit cu) {
        List<ClassOrInstantiableDeclarationHolder> list = new ArrayList<>();
        cu.findAll(ClassOrInterfaceDeclaration.class).forEach(c -> list.add(new ClassOrInstantiableDeclarationHolder(c)));
        return list;
    }

    private static class ClassOrInstantiableDeclarationHolder {
        final ClassOrInterfaceDeclaration clazz;
        ClassOrInstantiableDeclarationHolder(ClassOrInterfaceDeclaration clazz) { this.clazz = clazz; }
    }
}
