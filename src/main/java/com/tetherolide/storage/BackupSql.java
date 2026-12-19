package com.tetherolide.storage;

import java.util.ArrayList;
import java.util.List;

/** Lexical helpers that split and inspect backed-up SQL without executing it. */
final class BackupSql {

    private BackupSql() {
    }

    static List<String> splitStatements(String sql) {
        ArrayList<String> statements = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        int index = 0;
        while (index < sql.length()) {
            char character = sql.charAt(index);
            if (isQuote(character)) {
                int stop = skipQuoted(sql, index);
                current.append(sql, index, stop);
                index = stop;
            } else if (isLineComment(sql, index)) {
                index = skipLineComment(sql, index);
            } else if (isBlockComment(sql, index)) {
                index = skipBlockComment(sql, index);
            } else if (character == ';') {
                addStatement(statements, current);
                index++;
            } else {
                current.append(character);
                index++;
            }
        }
        addStatement(statements, current);
        return statements;
    }

    static boolean isQuote(char character) {
        return character == '\'' || character == '"';
    }

    static int skipQuoted(String sql, int index) {
        char quote = sql.charAt(index);
        int end = index + 1;
        while (end < sql.length()) {
            char next = sql.charAt(end);
            if (next == quote) {
                if (end + 1 < sql.length() && sql.charAt(end + 1) == quote) {
                    end += 2;
                    continue;
                }
                break;
            }
            end++;
        }
        return end + 1 > sql.length() ? sql.length() : end + 1;
    }

    static boolean isLineComment(String sql, int index) {
        return sql.charAt(index) == '-' && index + 1 < sql.length()
                && sql.charAt(index + 1) == '-';
    }

    static int skipLineComment(String sql, int index) {
        int end = sql.indexOf('\n', index);
        return end < 0 ? sql.length() : end;
    }

    static boolean isBlockComment(String sql, int index) {
        return sql.charAt(index) == '/' && index + 1 < sql.length()
                && sql.charAt(index + 1) == '*';
    }

    static int skipBlockComment(String sql, int index) {
        int end = sql.indexOf("*/", index + 2);
        return end < 0 ? sql.length() : end + 2;
    }

    static void addStatement(List<String> statements, StringBuilder current) {
        String statement = current.toString().trim();
        if (statement.length() > 0) {
            statements.add(statement);
        }
        current.setLength(0);
    }

    /** Blanks out string literals and quoted identifiers so keywords inside data are ignored. */
    static String stripLiterals(String sql) {
        StringBuilder output = new StringBuilder();
        int index = 0;
        while (index < sql.length()) {
            char character = sql.charAt(index);
            if (isQuote(character)) {
                index = skipQuoted(sql, index);
                output.append(' ');
            } else {
                output.append(character);
                index++;
            }
        }
        return output.toString();
    }

    static boolean containsWord(String text, String word) {
        int index = 0;
        while (index < text.length()) {
            int found = text.indexOf(word, index);
            if (found < 0) {
                return false;
            }
            int after = found + word.length();
            boolean beforeBoundary = found == 0
                    || (!Character.isLetterOrDigit(text.charAt(found - 1))
                        && text.charAt(found - 1) != '_');
            boolean afterBoundary = after >= text.length()
                    || (!Character.isLetterOrDigit(text.charAt(after))
                        && text.charAt(after) != '_');
            if (beforeBoundary && afterBoundary) {
                return true;
            }
            index = after;
        }
        return false;
    }

    static boolean startsWithIgnoreCase(String text, String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    static boolean containsIgnoreCase(String text, String part) {
        return text.toUpperCase(java.util.Locale.ROOT).contains(part.toUpperCase(java.util.Locale.ROOT));
    }

    static String summarize(String statement) {
        int newline = statement.indexOf('\n');
        String first = newline < 0 ? statement : statement.substring(0, newline);
        first = first.trim();
        if (first.length() > 60) {
            first = first.substring(0, 60) + "...";
        }
        return first;
    }
}
