// Adds the native libraries in ../android to the generated Gradle build.
const { withSettingsGradle } = require('expo/config-plugins');

const MARKER = '// libre-vpn native libraries';
const BLOCK = `
${MARKER}
['tunnel-core', 'engine-wireguard'].each { name ->
  include ":\${name}"
  project(":\${name}").projectDir = new File(rootDir, "../../android/\${name}")
}
`;

module.exports = (config) =>
  withSettingsGradle(config, (c) => {
    if (!c.modResults.contents.includes(MARKER)) c.modResults.contents += BLOCK;
    return c;
  });
