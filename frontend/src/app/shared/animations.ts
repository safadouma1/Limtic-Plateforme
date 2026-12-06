import { Directive, ElementRef, OnDestroy, PLATFORM_ID, effect, inject, input } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';

const mouvementReduit = () => typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;

/** Fait apparaître l'élément (fondu + glissement) quand il entre dans la fenêtre. */
@Directive({ selector: '[appReveal]', host: { class: 'reveal' } })
export class RevealDirective implements OnDestroy {
  private el = inject(ElementRef<HTMLElement>);
  private obs?: IntersectionObserver;
  constructor() {
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    const e = this.el.nativeElement as HTMLElement;
    if (mouvementReduit() || typeof IntersectionObserver === 'undefined') { e.classList.add('visible'); return; }
    this.obs = new IntersectionObserver(es => es.forEach(x => {
      if (x.isIntersecting) { e.classList.add('visible'); this.obs?.disconnect(); }
    }), { threshold: 0.12 });
    this.obs.observe(e);
  }
  ngOnDestroy() { this.obs?.disconnect(); }
}

/** Compteur animé : affiche la valeur en montant de 0 à la cible (respecte « réduire les animations »). */
@Directive({ selector: '[appCompteur]' })
export class CompteurDirective implements OnDestroy {
  appCompteur = input<number | null | undefined>(0);
  private el = inject(ElementRef<HTMLElement>);
  private navigateur = isPlatformBrowser(inject(PLATFORM_ID));
  private raf = 0;
  constructor() {
    effect(() => {
      const cible = this.appCompteur() ?? 0;
      const e = this.el.nativeElement as HTMLElement;
      if (!this.navigateur || mouvementReduit() || cible <= 0) { e.textContent = this.format(cible); return; }
      cancelAnimationFrame(this.raf);
      const t0 = performance.now(), duree = 900;
      const pas = (t: number) => {
        const k = Math.min(1, (t - t0) / duree), v = cible * (1 - Math.pow(1 - k, 3));
        e.textContent = this.format(k < 1 ? Math.round(v) : cible);
        if (k < 1) this.raf = requestAnimationFrame(pas);
      };
      this.raf = requestAnimationFrame(pas);
    });
  }
  private format(n: number) { return new Intl.NumberFormat('fr-FR').format(n); }
  ngOnDestroy() { cancelAnimationFrame(this.raf); }
}
