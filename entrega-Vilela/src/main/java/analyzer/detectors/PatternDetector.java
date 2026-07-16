package analyzer.detectors;

import com.github.javaparser.ast.CompilationUnit;
import analyzer.model.DetectionResult;

import java.util.List;

/*
 * Contrato comum a todos os detectores de padrão de projeto.
 *
 * Nenhuma implementação desta interface
 * pode usar o nome de classes, métodos, campos ou variáveis como critério de
 * detecção. Nomes só podem ser lidos depois que o padrão já foi confirmado
 * estruturalmente, unicamente para compor as strings de saída (vantagem/risco)
 * de forma contextualizada.
 */
public interface PatternDetector {

    /*
     * Executa a detecção sobre uma unidade de compilação específica, tendo
     * acesso a todas as demais unidades carregadas na mesma execução.
     */
    List<DetectionResult> detect(CompilationUnit target, List<CompilationUnit> allUnits);

    //Nome do padrão, usado apenas para logging interno da ferramenta
    String getPatternName();
}
