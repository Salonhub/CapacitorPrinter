import resolve from '@rollup/plugin-node-resolve';
import commonjs from '@rollup/plugin-commonjs';
import terser from '@rollup/plugin-terser';

export default [
	// browser-friendly UMD build

	{
		input: 'src/main.js',
		output: {
			name: 'CapacitorPrinter',
			file: 'dist/capacitor-printer.umd.js',
			sourcemap: true,
			format: 'umd',
			exports: 'named'
		},
		plugins: [
			resolve(),
			commonjs(),
			terser()
		]
	},

	// self-contained ES module build

	{
		input: 'src/main.js',
		output: {
			file: 'dist/capacitor-printer.esm.js',
			sourcemap: true,
			format: 'es'
		},
		plugins: [
			resolve(),
			commonjs(),
			terser()
		]
	}
];
