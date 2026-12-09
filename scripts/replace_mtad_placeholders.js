#!/usr/bin/env node

/**
 * Safe replacement script for mtad.yaml placeholders.
 * This script replaces sed to avoid issues with special characters in replacement values.
 */

const fs = require('fs');

function safeReplace(content, placeholder, replacement) {
    /**
     * Safely replace a placeholder with a replacement value.
     * Uses literal string replacement to avoid issues with special regex characters.
     */
    return content.split(placeholder).join(replacement);
}

function main() {
    const args = process.argv.slice(2);
    
    const secure = args.length === 3;
    if (!secure && args.length !== 8) {
        console.error('Usage: node replace_mtad_placeholders.js <input_file> <app_version> <deployment_name>');
        console.error('Usage: node replace_mtad_placeholders.js <input_file> <app_version> <region_id> <cluster_id> <base_domain> <client_id> <client_secret> <deployment_name>');
        process.exit(1);
    }
    
    const [inputFile, appVersion] = args;
    const deploymentName = secure ? args[2] : args[7];
    const parameters = ['region-id', 'cluster-id', 'base-domain', 'client-id', 'client-secret'];
    const mangledVersion = appVersion.replace(/\./g, '_');

    try {
        // Read the input file
        let content = fs.readFileSync(inputFile, 'utf8');
        
        // Perform safe replacements
        content = safeReplace(content, '<app-version>', appVersion);
        content = safeReplace(content, '<mangled-version>', mangledVersion);
        parameters.forEach((name, index) => {
            // The multiapps plugin resolves these from __MTA___ environment variables.
            const value = secure ? '${' + name + '}' : args[index + 2];
            content = safeReplace(content, `<${name}>`, value);
        });
        content = safeReplace(content, '<deployment-name>', deploymentName);
        // Handle the connector name replacement (using regex for end-of-line matching)
        const namePattern = /name: sap-(rfc|odata)-connector$/gm;
        content = content.replace(namePattern, `name: ${deploymentName}`);
        
        // Write the modified content back
        fs.writeFileSync(inputFile, content, 'utf8');
        
        console.log(`Successfully replaced placeholders in ${inputFile}`);

    } catch (error) {
        console.error(`Error processing file: ${error.message}`);
        process.exit(1);
    }
}

if (require.main === module) {
    main();
}
