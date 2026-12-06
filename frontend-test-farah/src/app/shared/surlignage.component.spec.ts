import { TestBed } from '@angular/core/testing';
import { SurlignageComponent } from './surlignage.component';

describe('SurlignageComponent', () => {
  it('surligne uniquement les segments trouvés, sans interpréter de HTML', () => {
    const f = TestBed.createComponent(SurlignageComponent);
    f.componentRef.setInput('segments', [{ t: 'La ', m: false }, { t: 'segmentation', m: true }, { t: ' <b>x</b>', m: false }]);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelectorAll('mark').length).toBe(1);
    expect(el.querySelector('mark')!.textContent).toBe('segmentation');
    expect(el.querySelector('b')).toBeNull();
    expect(el.textContent).toContain('<b>x</b>');
  });
});
