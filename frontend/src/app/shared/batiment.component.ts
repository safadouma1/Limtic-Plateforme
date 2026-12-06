import { Component } from '@angular/core';

/** Illustration au trait des bâtiments de l'ISI (pied de la barre latérale, page de connexion). */
@Component({
  selector: 'app-batiment',
  template: `
  <svg viewBox="0 0 220 90" fill="none" stroke="currentColor" stroke-width="1.2" aria-hidden="true">
    <path d="M4 86h212" />
    <path d="M18 86V44h40v42M24 50h8M38 50h8M24 58h8M38 58h8M24 66h8M38 66h8M24 74h8M38 74h8" />
    <path d="M58 86V30l26-12 26 12v56" />
    <path d="M66 38h8M80 38h8M94 38h8M66 48h8M80 48h8M94 48h8M66 58h8M80 58h8M94 58h8M66 68h8M94 68h8M78 86V70h12v16" />
    <path d="M110 86V36h46v50M116 42h6M126 42h6M136 42h6M146 42h6M116 52h6M126 52h6M136 52h6M146 52h6M116 62h6M126 62h6M136 62h6M146 62h6M116 72h6M146 72h6" />
    <path d="M156 86V52h34v34M162 58h6M172 58h6M182 58h4M162 66h6M172 66h6M162 74h6M172 74h6" />
    <path d="M196 86V70M196 70c-6 0-8-8-2-11 1-6 9-6 10 0 6 3 4 11-2 11M200 86V72" />
    <path d="M10 86V76M10 76c-4 0-6-6-1-8 1-4 7-4 8 0 4 2 2 8-1 8" />
  </svg>`,
  styles: [`:host { display:block; } svg { width:100%; height:auto; opacity:.55; }`],
})
export class BatimentComponent {}
