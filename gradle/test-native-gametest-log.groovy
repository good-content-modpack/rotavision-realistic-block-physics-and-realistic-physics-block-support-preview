// Offline unit controls: run with groovy.ui.GroovyMain, not Gradle or Forge.
Closure parse = new GroovyShell().evaluate(new File('gradle/native-gametest-log.groovy'))
def header = '[27Dec2026 10:51:00.000] [Server thread/INFO] '
def logger = '[net.minecraft.gametest.framework.GameTestServer/]: '
def line = header + logger
def completed = '========== 7 GAME TESTS COMPLETE ======'
def passed = 'All 7 required tests passed :)'
def valid = line + completed + '\r\n' + line + passed + '\r\n'
parse(valid, 7)
parse('[Server thread/INFO] ' + logger + completed + '\n' + line + passed + '\n', 7)
parse(valid + header + '[example.Mod/]: quoted [main/ERROR] payload\n', 7)

def lookalike = '[example.net.minecraft.gametest.framework.GameTestServer/]: '
def quoted = '[example.Mod/]: wrapped message: ' + logger
for (String invalid : [valid.replace(logger, quoted), valid.replace(logger, lookalike),
                       valid.replace('thread/INFO', 'thread/DEBUG'), valid.replace('All 7', 'All 6'),
                       line + completed + '\n', valid + valid, valid + '[main/ERROR] failure\n',
                       valid + header + '[example.Mod/]: Mixin apply failed\n']) {
    boolean rejected = false
    try { parse(invalid, 7) } catch (IllegalArgumentException expected) { rejected = true }
    assert rejected: 'expected rejection for ' + invalid
}
println 'Native GameTest log parser: 11 unit cases passed'
