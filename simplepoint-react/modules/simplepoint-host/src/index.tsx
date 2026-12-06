import {applyInitialHtmlAttributes} from './utils/initHtmlAttributes';

applyInitialHtmlAttributes();
// Consume React and federated libraries only after the shared scope initializes.
void import('./bootstrap');
