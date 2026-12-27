// Pure parser shared by the native fixture task and offline parser tests.
return { String text, int required ->
    def errors = text.readLines().findAll {
        (it =~ /^(?:\[[^\]\r\n]+\]\s+)?\[(?:[^\]\r\n]+\/)?(?:ERROR|FATAL)\](?:\s|$)/) || it.contains('Mixin apply failed')
    }
    if (errors) throw new IllegalArgumentException("Native failed-operation/ERROR/FATAL: ${errors.take(8)}")
    // Forge file logs put the logger immediately after the thread/severity field.
    // Do not search within another logger's message or accept a substring logger name.
    def prefix = /(?m)^(?:\[[^\]\r\n]+\] )?\[[^\]\r\n]+\/INFO\] \[net\.minecraft\.gametest\.framework\.GameTestServer\/\]: /
    def complete = (text =~ (prefix + /=+ ([0-9]+) GAME TESTS COMPLETE =+[^\S\r\n]*$/)).collect { it[1].toInteger() }
    def passed = (text =~ (prefix + /All ([0-9]+) required tests passed :\)[^\S\r\n]*$/)).collect { it[1].toInteger() }
    if (complete != [required] || passed != [required])
        throw new IllegalArgumentException("Incomplete native profile: expected=${required}; completed=${complete}; passed=${passed}")
}
