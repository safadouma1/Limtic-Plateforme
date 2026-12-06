import { Component, input } from '@angular/core';
import { Segment } from '../core/models/recherche.model';

/** Affiche un extrait découpé en segments, les termes trouvés étant surlignés (sans innerHTML, donc sans risque XSS). */
@Component({
  selector: 'app-surlignage',
  template: `@for (s of segments(); track $index) {@if (s.m) {<mark>{{ s.t }}</mark>} @else {{{ s.t }}}}`,
  styles: [`mark { background: var(--highlight, #e6f4c9); color: inherit; padding: 0 2px; border-radius: 3px; font-weight: 600; }`],
})
export class SurlignageComponent { segments = input<Segment[] | null>([]); }
