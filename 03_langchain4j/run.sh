#!/usr/bin/env bash
#
# Launcher for the LangChain4j examples: loads the token from the project-root .env,
# then runs the chosen example with JBang from this directory.
#
# Usage:
#   ./run.sh                        # defaults to _03_01_SimpleChatbot.java
#   ./run.sh _03_02_StreamingChatbot.java
#   ./run.sh _03_03_StreamingChatbotMemory.java
#   ./run.sh _03_04_StreamingChatbotMultiSessionMemory.java
#   ./run.sh _03_05_StreamingChatbotFileMemory.java
#   ./run.sh _03_06_SimpleRag.java
#   ./run.sh _03_07_FunctionCalling.java
#   ./run.sh _03_08_McpClient.java
#   ./run.sh _03_09_AgentWorkflow.java
#   ./run.sh _03_10_AgentSupervisor.java

set -euo pipefail

# Directory of this script (so it works from anywhere).
DIR="$(dirname "$0")"

# Load environment variables from the project-root .env.
# The .env file is expected to contain: OVH_AI_ENDPOINTS_ACCESS_TOKEN=...
set -a
source "$DIR/../.env"
set +a

# Default to the simple example if none is provided.
SCRIPT="${1:-_03_01_SimpleChatbot.java}"

# Run the selected example with JBang, from this script's own directory: the
# examples that persist their memory write .memory/ next to the script, and the
# JVM launched by JBang has no way to locate the .java file it runs.
cd "$DIR"
jbang "$SCRIPT"
