package ukma.jpay.security;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A terminal that answers prompts from a script, in order, and remembers everything printed.
 */
class ScriptedTerminal implements Terminal {

    private final Deque<String> answers;
    private final List<char[]> passwordsHandedOut = new ArrayList<>();
    private final List<String> prompts = new ArrayList<>();
    private final List<String> output = new ArrayList<>();

    ScriptedTerminal(String... answers) {
        this.answers = new ArrayDeque<>(List.of(answers));
    }

    @Override
    public String readLine(String prompt) {
        prompts.add(prompt);
        return answers.removeFirst();
    }

    @Override
    public char[] readPassword(String prompt) {
        prompts.add(prompt);
        char[] password = answers.removeFirst().toCharArray();
        passwordsHandedOut.add(password);
        return password;
    }

    @Override
    public void println(String line) {
        output.add(line);
    }

    List<String> prompts() {
        return prompts;
    }

    List<String> output() {
        return output;
    }

    List<char[]> passwordsHandedOut() {
        return passwordsHandedOut;
    }
}
