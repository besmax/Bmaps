/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.kotlin.lexer.KotlinLexer;
import org.jetbrains.kotlin.lexer.KtTokens;

class EngineReferences {
    public static void main(String[] args) throws Exception {
        var lexer = new KotlinLexer();
        for (String file : args) {
            var code = new StringBuilder();
            lexer.start(Files.readString(Path.of(file)));
            while (lexer.getTokenType() != null) {
                var token = lexer.getTokenType();
                if (token == KtTokens.IDENTIFIER || token == KtTokens.DOT) {
                    code.append(lexer.getTokenText().replace("`", ""));
                } else if (token == KtTokens.PACKAGE_KEYWORD) {
                    code.append("package ");
                } else if (KtTokens.COMMENTS.contains(token)) {
                    code.append(' ');
                } else {
                    code.append(token == KtTokens.WHITE_SPACE ? ' ' : ';');
                }
                lexer.advance();
            }
            System.out.println(code);
        }
    }
}
