package analyzer.model;

/*
 * Representa uma ocorrência de padrão de projeto detectada estruturalmente.
 *
 * Cada instância corresponde exatamente a um bloco de saída no formato exigido:
 *
 *   [PADRÃO DETECTADO] <nome do padrão>
 *   Elementos identificados: <...>
 *   Vantagem neste contexto: <...>
 *   Risco/desvantagem neste contexto: <...>
 *
 * As strings de vantagem/risco nunca são texto fixo: são montadas em tempo de
 * execução pelos detectores a partir de elementos concretos extraídos da AST
 * (nome real da classe, linha do construtor, nome do campo estático, etc.),
 * conforme exigido no enunciado ("devem referenciar algo concreto do código
 * analisado, não textos fixos genéricos").
 */
public class DetectionResult {

    private final String patternName;
    private final String elementsIdentified;
    private final String advantage;
    private final String risk;

    public DetectionResult(String patternName, String elementsIdentified, String advantage, String risk) {
        this.patternName = patternName;
        this.elementsIdentified = elementsIdentified;
        this.advantage = advantage;
        this.risk = risk;
    }

    public String getPatternName() {
        return patternName;
    }

    //Formata o resultado exatamente no layout de saída exigido.
    public String toReportBlock() {
        StringBuilder sb = new StringBuilder();
        sb.append("[PADRÃO DETECTADO] ").append(patternName).append(System.lineSeparator());
        sb.append("Elementos identificados: ").append(elementsIdentified).append(System.lineSeparator());
        sb.append("Vantagem neste contexto: ").append(advantage).append(System.lineSeparator());
        sb.append("Risco/desvantagem neste contexto: ").append(risk).append(System.lineSeparator());
        return sb.toString();
    }
}
