/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles;
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment;
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer;
import org.jetbrains.kotlin.com.intellij.psi.PsiElement;
import org.jetbrains.kotlin.com.intellij.psi.PsiErrorElement;
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.kdoc.parser.KDocKnownTag;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.*;

class CheckMirKdoc {
    private int declarations;
    private int failures;

    private void report(String path, PsiElement element, String problem) {
        var document = element.getContainingFile().getViewProvider().getDocument();
        int line = document.getLineNumber(element.getTextOffset()) + 1;
        System.out.printf("%s:%d: %s%n", path, line, problem);
        failures++;
    }

    private void visit(String path, String owner, KtDeclaration declaration, KtClassOrObject parent) {
        if (declaration.hasModifier(KtTokens.PRIVATE_KEYWORD) || declaration.hasModifier(KtTokens.INTERNAL_KEYWORD)) return;
        String name;
        if (declaration instanceof KtSecondaryConstructor) name = "constructor";
        else if (declaration instanceof KtNamedDeclaration named && named.getName() != null) name = named.getName();
        else return;

        var qualified = owner.isEmpty() ? name : owner + "." + name;
        var doc = declaration.getDocComment();
        boolean documented = doc != null && !doc.getDefaultSection().getContent().isBlank();
        if (!documented && declaration instanceof KtParameter && parent != null && parent.getDocComment() != null) {
            var property = parent.getDocComment().findSectionByTag(KDocKnownTag.PROPERTY, name);
            documented = property != null && !property.getContent().isBlank();
        }
        declarations++;
        if (!documented) report(path, declaration, "Missing KDoc for " + qualified);
        if (declaration instanceof KtClassOrObject type) {
            for (var parameter : type.getPrimaryConstructorParameters()) {
                if (parameter.hasValOrVar()) visit(path, qualified, parameter, type);
            }
            for (var member : type.getDeclarations()) visit(path, qualified, member, type);
        }
    }

    public static void main(String[] args) throws Exception {
        var lifetime = Disposer.newDisposable();
        var check = new CheckMirKdoc();
        try {
            var environment = KotlinCoreEnvironment.createForProduction(lifetime, new CompilerConfiguration(),
                    EnvironmentConfigFiles.JVM_CONFIG_FILES);
            var factory = new KtPsiFactory(environment.getProject(), false);
            for (String file : args) {
                var path = Path.of(file);
                var syntax = factory.createFile(path.getFileName().toString(), Files.readString(path));
                for (var error : PsiTreeUtil.findChildrenOfType(syntax, PsiErrorElement.class)) {
                    check.report(file, error, error.getErrorDescription());
                }
                for (var declaration : syntax.getDeclarations()) check.visit(file, "", declaration, null);
            }
        } finally {
            Disposer.dispose(lifetime);
        }
        System.out.printf("Checked %d declarations in %d Kotlin files; %d issues%n",
                check.declarations, args.length, check.failures);
        if (check.failures != 0) System.exit(1);
    }
}
