#!/usr/bin/env node
/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */

// Collects every error-level problem IDEA reports for the mixin sources, using the IntelliJ MCP server.
//
// Usage:
//   node scripts/mixin-problems.mjs [--port <port>] [--project <path>] [--batch <files>] [--timeout <ms>] [--json] [<file>...]
//
// Exit codes: 0 = no errors, 1 = errors found, 2 = the MCP server could not be reached or answered with an error.
//
// The MCP server has to be enabled in the IDE (Settings | Tools | MCP Server). It publishes the SSE endpoint on
// http://127.0.0.1:64342 by default.

import { existsSync, readFileSync, readdirSync } from "node:fs";
import { dirname, join, relative, resolve, isAbsolute, sep } from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const PROJECT_ROOT = resolve(__dirname, "..");
const DEFAULT_PORT = 64342;
const DEFAULT_BATCH_SIZE = 25;
const DEFAULT_TIMEOUT_MS = 180_000;
const PROTOCOL_VERSION = "2025-03-26";

function parseArguments(argv) {
    const options = {
        port: Number(process.env.IDEA_MCP_PORT ?? DEFAULT_PORT),
        project: process.env.IDEA_PROJECT ?? PROJECT_ROOT,
        batchSize: DEFAULT_BATCH_SIZE,
        timeout: DEFAULT_TIMEOUT_MS,
        json: false,
        files: [],
    };

    for (let index = 0; index < argv.length; index++) {
        const argument = argv[index];

        switch (argument) {
            case "--port":
                options.port = Number(argv[++index]);
                break;
            case "--project":
                options.project = resolve(argv[++index]);
                break;
            case "--batch":
                options.batchSize = Number(argv[++index]);
                break;
            case "--timeout":
                options.timeout = Number(argv[++index]);
                break;
            case "--json":
                options.json = true;
                break;
            case "--help":
            case "-h":
                options.help = true;
                break;
            default:
                if (argument.startsWith("-")) {
                    throw new Error(`Unknown option: ${argument}`);
                }
                options.files.push(argument);
        }
    }

    for (const key of ["port", "batchSize", "timeout"]) {
        if (!Number.isInteger(options[key]) || options[key] <= 0) {
            throw new Error(`--${key} expects a positive integer`);
        }
    }

    return options;
}

/** Resolves every source file registered in the mixin configurations of the project. */
function mixinSourceFiles(projectRoot) {
    const resources = join(projectRoot, "src", "main", "resources");
    const configs = readdirSync(resources).filter(name => name.endsWith(".mixins.json"));
    const files = new Set();

    for (const config of configs) {
        const { package: basePackage = "", mixins = [], client = [], server = [] } = JSON.parse(
            readFileSync(join(resources, config), "utf8"),
        );
        const packagePath = basePackage ? basePackage.split(".") : [];

        for (const entry of [...mixins, ...client, ...server]) {
            const path = join("src", "main", "java", ...packagePath, ...entry.split(".")) + ".java";

            if (existsSync(join(projectRoot, path))) {
                files.add(path);
            }
        }
    }

    return [...files].sort();
}

function toProjectPath(projectRoot, path) {
    const absolute = isAbsolute(path) ? path : resolve(projectRoot, path);
    return relative(projectRoot, absolute).split(sep).join("/");
}

/** Minimal MCP client for the IDEA server, which only speaks the HTTP + SSE transport. */
class IdeaMcpClient {
    #pending = new Map();
    #nextId = 1;
    #endpoint = null;
    #endpointReady;
    #resolveEndpoint;
    #rejectEndpoint;
    #reader = null;
    #abort = new AbortController();
    #closed = false;

    constructor({ port, timeout }) {
        this.port = port;
        this.timeout = timeout;
        this.#endpointReady = new Promise((resolve, reject) => {
            this.#resolveEndpoint = resolve;
            this.#rejectEndpoint = reject;
        });
    }

    get baseUrl() {
        return `http://127.0.0.1:${this.port}`;
    }

    async connect() {
        let response;

        try {
            response = await fetch(`${this.baseUrl}/sse`, {
                headers: { Accept: "text/event-stream" },
                signal: this.#abort.signal,
            });
        } catch (error) {
            throw new Error(`Cannot reach the IDEA MCP server on port ${this.port} (${error.message})`);
        }

        if (!response.ok) {
            throw new Error(`The IDEA MCP server answered ${response.status} on /sse`);
        }

        void this.#readStream(response.body);
        this.#endpoint = await Promise.race([
            this.#endpointReady,
            new Promise((_, reject) => setTimeout(() => reject(new Error("Timed out waiting for the MCP endpoint")), this.timeout)),
        ]);

        await this.#request("initialize", {
            protocolVersion: PROTOCOL_VERSION,
            capabilities: {},
            clientInfo: { name: "liquidbounce-mixin-problems", version: "1.0.0" },
        });
        await this.#notify("notifications/initialized");
    }

    async callTool(name, args) {
        const response = await this.#request("tools/call", { name, arguments: args });

        if (response.result?.isError) {
            throw new Error(`Tool ${name} failed: ${response.result.content?.[0]?.text ?? "unknown error"}`);
        }

        return response.result?.structuredContent ?? JSON.parse(response.result.content[0].text);
    }

    close() {
        this.#closed = true;
        this.#abort.abort();
        void this.#reader?.cancel().catch(() => {});
        for (const { reject } of this.#pending.values()) {
            reject(new Error("Connection closed"));
        }
        this.#pending.clear();
    }

    async #readStream(body) {
        const reader = body.getReader();
        const decoder = new TextDecoder();
        let buffer = "";

        this.#reader = reader;

        try {
            for (;;) {
                const { value, done } = await reader.read();

                if (done) {
                    break;
                }

                buffer += decoder.decode(value, { stream: true });

                let boundary;
                while ((boundary = buffer.search(/\r?\n\r?\n/)) !== -1) {
                    const raw = buffer.slice(0, boundary);
                    buffer = buffer.slice(boundary).replace(/^\r?\n\r?\n/, "");
                    this.#handleEvent(raw);
                }
            }
        } catch (error) {
            if (error.name !== "AbortError" && !this.#closed) {
                this.#rejectEndpoint(error);
            }
        }
    }

    #handleEvent(raw) {
        let event = "message";
        const data = [];

        for (const line of raw.split(/\r?\n/)) {
            if (!line || line.startsWith(":")) {
                continue;
            }

            if (line.startsWith("event:")) {
                event = line.slice(6).trim();
            } else if (line.startsWith("data:")) {
                data.push(line.slice(5).replace(/^ /, ""));
            }
        }

        if (event === "endpoint") {
            this.#resolveEndpoint(data.join("\n"));
            return;
        }

        if (data.length === 0) {
            return;
        }

        const message = JSON.parse(data.join("\n"));
        const pending = this.#pending.get(message.id);

        if (pending) {
            this.#pending.delete(message.id);
            pending.settle(message);
        }
    }

    async #notify(method, params) {
        const response = await fetch(`${this.baseUrl}${this.#endpoint}`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ jsonrpc: "2.0", method, params }),
        });

        if (!response.ok) {
            throw new Error(`The IDEA MCP server rejected ${method} with ${response.status}`);
        }
    }

    async #request(method, params) {
        const id = this.#nextId++;

        const answer = new Promise((resolve, reject) => {
            const timer = setTimeout(() => {
                if (this.#pending.delete(id)) {
                    reject(new Error(`Timed out after ${this.timeout}ms waiting for ${method}`));
                }
            }, this.timeout);

            this.#pending.set(id, {
                settle: message => {
                    clearTimeout(timer);

                    if (message.error) {
                        reject(new Error(`${method} failed: ${message.error.message ?? JSON.stringify(message.error)}`));
                    } else {
                        resolve(message);
                    }
                },
                reject: error => {
                    clearTimeout(timer);
                    reject(error);
                },
            });
        });

        const response = await fetch(`${this.baseUrl}${this.#endpoint}`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ jsonrpc: "2.0", id, method, params }),
        });

        if (!response.ok) {
            const pending = this.#pending.get(id);
            this.#pending.delete(id);
            pending?.reject(new Error(`The IDEA MCP server rejected ${method} with ${response.status}`));
        }

        return answer;
    }
}

/** Splits the files into batches and collects the error-level problems IDEA reports for them. */
async function collectProblems(client, project, files, batchSize, timeout) {
    const problems = [];
    const skipped = [];
    const incomplete = [];

    for (let offset = 0; offset < files.length; offset += batchSize) {
        const batch = files.slice(offset, offset + batchSize);
        const result = await client.callTool("lint_files", {
            projectPath: project,
            files: batch,
            min_severity: "error",
            timeout,
        });

        for (const item of result.items ?? []) {
            if (item.notAnalyzedReason) {
                skipped.push({ filePath: item.filePath, reason: item.notAnalyzedReason });
                continue;
            }

            if (item.timedOut) {
                incomplete.push(item.filePath);
                continue;
            }

            for (const problem of item.problems ?? []) {
                if (problem.severity?.toUpperCase() === "ERROR") {
                    problems.push({ filePath: item.filePath, ...problem });
                }
            }
        }

        if (result.more) {
            incomplete.push(...batch);
        }
    }

    return { problems, skipped, incomplete };
}

/** Re-checks single files, so a batch that ran out of budget does not hide problems. */
async function collectProblemsPerFile(client, project, files, timeout) {
    const result = { problems: [], skipped: [], incomplete: [] };

    for (const file of files) {
        const answer = await client.callTool("get_file_problems", {
            projectPath: project,
            filePath: file,
            errorsOnly: true,
            timeout,
        });

        for (const problem of answer.errors ?? []) {
            if (problem.severity?.toUpperCase() === "ERROR") {
                result.problems.push({ filePath: answer.filePath ?? file, ...problem });
            }
        }

        if (answer.timedOut) {
            result.incomplete.push(file);
        }
    }

    return result;
}

function printReport({ problems, skipped, incomplete }, { fileCount, port, project }) {
    console.log(`Checked ${fileCount} mixin source file(s) through the IDEA MCP server on port ${port} (${project})`);

    if (skipped.length > 0) {
        console.log(`\nSkipped ${skipped.length} file(s) IDEA did not analyze:`);
        for (const { filePath, reason } of skipped) {
            console.log(`  ${filePath} — ${reason}`);
        }
    }

    if (incomplete.length > 0) {
        console.log(`\nAnalysis was incomplete for ${incomplete.length} file(s):`);
        for (const filePath of incomplete) {
            console.log(`  ${filePath}`);
        }
    }

    if (problems.length === 0) {
        console.log("\nNo errors found.");
        return;
    }

    const byFile = new Map();
    for (const problem of problems) {
        if (!byFile.has(problem.filePath)) {
            byFile.set(problem.filePath, []);
        }
        byFile.get(problem.filePath).push(problem);
    }

    console.log("");

    for (const [filePath, fileProblems] of byFile) {
        console.log(filePath);

        for (const problem of fileProblems) {
            const position = problem.line ? `${problem.line}:${problem.column ?? 1}` : "-";
            console.log(`  ${position}  ${problem.severity}  ${problem.description}`);

            if (problem.lineText) {
                console.log(`      ${problem.lineText.trim()}`);
            }
        }

        console.log("");
    }

    const fileWord = byFile.size === 1 ? "file" : "files";
    console.log(`${problems.length} error(s) in ${byFile.size} ${fileWord}.`);
}

async function main() {
    const options = parseArguments(process.argv.slice(2));

    if (options.help) {
        console.log("Usage: node scripts/mixin-problems.mjs [--port <port>] [--project <path>] [--batch <files>] [--timeout <ms>] [--json] [<file>...]");
        console.log("\nWithout file arguments every mixin registered in the *.mixins.json configurations is checked.");
        return 0;
    }

    const files = options.files.length > 0
        ? options.files.map(file => toProjectPath(options.project, file))
        : mixinSourceFiles(options.project);

    if (files.length === 0) {
        console.log("No mixin sources found.");
        return 0;
    }

    const client = new IdeaMcpClient(options);
    let exitCode = 0;

    try {
        await client.connect();

        let report = await collectProblems(client, options.project, files, options.batchSize, options.timeout);

        if (report.incomplete.length > 0) {
            const retried = await collectProblemsPerFile(client, options.project, report.incomplete, options.timeout);
            report = {
                problems: [...report.problems, ...retried.problems],
                skipped: [...report.skipped, ...retried.skipped],
                incomplete: retried.incomplete,
            };
        }

        report.problems.sort((left, right) =>
            left.filePath.localeCompare(right.filePath) || (left.line ?? 0) - (right.line ?? 0));

        if (options.json) {
            console.log(JSON.stringify({ files: files.length, ...report }, null, 2));
        } else {
            printReport(report, { fileCount: files.length, port: options.port, project: options.project });
        }

        exitCode = report.problems.length > 0 ? 1 : 0;
    } catch (error) {
        console.error(`error: ${error.message}`);
        exitCode = 2;
    } finally {
        client.close();
    }

    return exitCode;
}

process.exitCode = await main();

// The SSE connection is torn down explicitly, so the process is ended here once stdout has been flushed.
process.stdout.write("", () => process.exit(process.exitCode));
