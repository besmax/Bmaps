/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles;
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment;
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer;
import org.jetbrains.kotlin.com.intellij.psi.PsiElement;
import org.jetbrains.kotlin.com.intellij.psi.PsiErrorElement;
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.*;

class CheckKotlinStyle {
    private static final Pattern MUTABLE = Pattern.compile("\\bMutableStateFlow\\b");
    private record Finding(String key, int line, boolean review) {}
    private final List<Finding> findings = new ArrayList<>();

    private void report(PsiElement node, String key, boolean review) {
        var document = node.getContainingFile().getViewProvider().getDocument();
        findings.add(new Finding(key, 1 + document.getLineNumber(node.getTextOffset()), review));
    }

    private static int rank(KtDeclaration member) {
        if (member instanceof KtProperty) return 0;
        if (member instanceof KtAnonymousInitializer || member instanceof KtSecondaryConstructor) return 1;
        if (member instanceof KtObjectDeclaration obj && obj.isCompanion()) return 8;
        if (member instanceof KtClassOrObject) return 7;
        if (!(member instanceof KtNamedFunction)) return -1;
        if (member.hasModifier(KtTokens.OVERRIDE_KEYWORD)) return 2;
        if (member.hasModifier(KtTokens.PRIVATE_KEYWORD)) return 6;
        if (member.hasModifier(KtTokens.PROTECTED_KEYWORD)) return 5;
        if (member.hasModifier(KtTokens.INTERNAL_KEYWORD)) return 4;
        return 3;
    }

    private void checkType(KtClassOrObject type, String owner, boolean presentation) {
        boolean reviewMutableOwner = (presentation || owner.endsWith("ViewModel"))
                && !type.hasModifier(KtTokens.EXPECT_KEYWORD)
                && !(type instanceof KtClass klass && klass.isInterface());
        if (type.getText().lines().count() > 300) report(type, owner + " exceeds 300 lines", true);
        int highest = -1;
        for (var member : type.getDeclarations()) {
            if (member instanceof KtEnumEntry) continue;
            int order = rank(member);
            String name = member instanceof KtNamedDeclaration d ? d.getName() : "init";
            String key = owner + "." + name;
            if (order >= 0 && order < highest) report(member, "member order " + key, false);
            highest = Math.max(order, highest);
            if (member instanceof KtProperty property) checkProperty(property, key, reviewMutableOwner);
            if (member instanceof KtClassOrObject nested) checkType(nested, key, presentation);
        }
        for (var parameter : type.getPrimaryConstructorParameters()) {
            if (!parameter.hasValOrVar()) continue;
            String key = owner + "." + parameter.getName();
            if (reviewMutableOwner && parameter.isMutable()) report(parameter, "review mutable owner " + key, true);
            var ref = parameter.getTypeReference();
            if (!parameter.hasModifier(KtTokens.PRIVATE_KEYWORD) && ref != null && MUTABLE.matcher(ref.getText()).find()) {
                report(parameter, "exposed MutableStateFlow " + key, false);
            }
        }
    }

    private void checkProperty(KtProperty property, String key, boolean reviewMutableOwner) {
        if (reviewMutableOwner && property.isVar() && !property.hasModifier(KtTokens.ABSTRACT_KEYWORD)
                && !property.hasModifier(KtTokens.EXPECT_KEYWORD)) {
            report(property, "review mutable owner " + key, true);
        }
        if (!property.hasModifier(KtTokens.PRIVATE_KEYWORD) && exposesMutableFlow(property)) {
            report(property, "exposed MutableStateFlow " + key, false);
        }
    }

    private static boolean exposesMutableFlow(KtProperty property) {
        var type = property.getTypeReference();
        if (type != null) return MUTABLE.matcher(type.getText()).find();
        var value = property.getInitializer();
        if (value instanceof KtDotQualifiedExpression expr) value = expr.getSelectorExpression();
        return value instanceof KtCallExpression call && call.getCalleeExpression() != null
                && "MutableStateFlow".equals(call.getCalleeExpression().getText());
    }

    private List<Finding> scan(KtFile file) {
        for (var error : PsiTreeUtil.findChildrenOfType(file, PsiErrorElement.class)) {
            report(error, "syntax " + error.getErrorDescription(), false);
        }
        var packageSegments = Arrays.asList(file.getPackageFqName().asString().split("\\."));
        boolean presentation = packageSegments.contains("presentation");
        if (packageSegments.contains("ui")) {
            for (var directive : file.getImportDirectives()) {
                var name = directive.getImportedFqName();
                if (name != null && (name.asString().endsWith("Repository") ||
                        (directive.isAllUnder() && name.asString().endsWith(".repository")))) {
                    report(directive, "UI repository import " + name, false);
                }
            }
        }
        for (var declaration : file.getDeclarations()) {
            if (declaration instanceof KtProperty property) checkProperty(property, property.getName(), presentation);
            if (declaration instanceof KtClassOrObject type) {
                String name = type.getName();
                if (!type.hasModifier(KtTokens.PRIVATE_KEYWORD) && !file.getName().equals(name + ".kt")) {
                    report(type, "move type to " + name + ".kt", false);
                }
                checkType(type, name, presentation);
            }
        }
        for (var fn : PsiTreeUtil.findChildrenOfType(file, KtNamedFunction.class)) {
            if (fn.getText().lines().count() > 50) report(fn, fn.getName() + " exceeds 50 lines", true);
        }
        return findings;
    }

    public static void main(String[] args) throws Exception {
        var lifetime = Disposer.newDisposable();
        int failures = 0;
        try {
            var environment = KotlinCoreEnvironment.createForProduction(lifetime, new CompilerConfiguration(),
                    EnvironmentConfigFiles.JVM_CONFIG_FILES);
            var factory = new KtPsiFactory(environment.getProject(), false);
            for (int i = 1; i < args.length; i++) {
                Path path = Path.of(args[i]);
                Path old = Path.of(args[0], String.valueOf(i - 1));
                String name = path.getFileName().toString();
                var baseline = new ArrayList<String>();
                if (Files.exists(old)) {
                    var previous = factory.createFile(name, Files.readString(old));
                    for (var finding : new CheckKotlinStyle().scan(previous)) baseline.add(finding.key());
                }
                var current = factory.createFile(name, Files.readString(path));
                for (var finding : new CheckKotlinStyle().scan(current)) {
                    if (baseline.remove(finding.key())) continue;
                    System.out.printf("%s:%d: %s %s%n", path, finding.line(),
                            finding.review() ? "REVIEW" : "ERROR", finding.key());
                    if (!finding.review()) failures++;
                }
            }
        } finally {
            Disposer.dispose(lifetime);
        }
        if (failures != 0) System.exit(1);
    }
}
