package analyzer;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import analyzer.detectors.*;
import analyzer.model.DetectionResult;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/*
 * A ferramenta:
 *   1. Localiza todos os arquivos .java no caminho informado (arquivo único ou
 *      diretório, recursivamente).
 *   2. Faz o parsing de cada arquivo com JavaParser, gerando uma AST por
 *      arquivo.
 *   3. Executa cada PatternDetector (Singleton, Template Method, Strategy)
 *      sobre cada CompilationUnit, passando também a lista completa de
 *      CompilationUnits (necessário para o Strategy, que precisa enxergar
 *      interfaces e implementações que podem estar em arquivos diferentes).
 *   4. Imprime os resultados no formato padronizado exigido pelo enunciado.
 */
public class Main {

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Uso: java -jar pattern-analyzer.jar arquivo.java ou diretório");
            System.exit(1);
        }

        Path inputPath = Paths.get(args[0]);
        List<Path> javaFiles;
        try {
            javaFiles = collectJavaFiles(inputPath);
        } catch (IOException e) {
            System.err.println("Erro ao ler o caminho informado: " + e.getMessage());
            System.exit(1);
            return;
        }

        if (javaFiles.isEmpty()) {
            System.out.println("Nenhum arquivo .java encontrado em: " + inputPath);
            return;
        }

        JavaParser parser = new JavaParser(new ParserConfiguration());
        List<CompilationUnit> units = new ArrayList<>();
        Map<CompilationUnit, Path> sourceOf = new LinkedHashMap<>();

        for (Path file : javaFiles) {
            try {
                String content = Files.readString(file);
                var parseResult = parser.parse(content);
                if (parseResult.isSuccessful() && parseResult.getResult().isPresent()) {
                    CompilationUnit cu = parseResult.getResult().get();
                    units.add(cu);
                    sourceOf.put(cu, file);
                } else {
                    System.err.println("Falha ao analisar " + file + ": " + parseResult.getProblems());
                }
            } catch (IOException e) {
                System.err.println("Erro lendo " + file + ": " + e.getMessage());
            }
        }

        List<PatternDetector> detectors = List.of(
                new SingletonDetector(),
                new TemplateMethodDetector(),
                new StrategyDetector()
        );

        int totalFound = 0;
        for (CompilationUnit cu : units) {
            Path file = sourceOf.get(cu);
            List<DetectionResult> fileResults = new ArrayList<>();
            for (PatternDetector detector : detectors) {
                fileResults.addAll(detector.detect(cu, units));
            }

            if (!fileResults.isEmpty()) {
                System.out.println("Arquivo: " + file);
                for (DetectionResult r : fileResults) {
                    System.out.println(r.toReportBlock());
                }
                totalFound += fileResults.size();
            }
        }

        if (totalFound == 0) {
            System.out.println("Nenhum padrão de projeto foi identificado estruturalmente no(s) arquivo(s) analisado(s).");
        }
    }

    private static List<Path> collectJavaFiles(Path input) throws IOException {
        if (Files.isRegularFile(input)) {
            return input.toString().endsWith(".java") ? List.of(input) : List.of();
        }
        try (Stream<Path> walk = Files.walk(input)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .collect(Collectors.toList());
        }
    }
}
