#!/usr/bin/env python3
"""Apply curated local-only demo from the companion ZIP to an AutoPartsStore checkout.
No git hooks or network access. All changed existing files are backed up first.
"""
from pathlib import Path
from datetime import datetime
from zipfile import ZipFile
import argparse
import shutil
import sys

FILES = [
    "DEMO_FAPI_STORE.md", "FIXES_2026-11-25.md", "README.md",
    "frontend/.env.example", "frontend/src/api/api.ts",
    "frontend/src/api/partFinderApi.ts", "frontend/src/pages/VinFinder.css",
    "frontend/src/pages/VinPage.tsx", "frontend/src/pages/CatalogPage.tsx",
    "src/main/java/ru/mirea/autopartsstore/finder/PartFinderService.java",
    "src/main/java/ru/mirea/autopartsstore/finder/SearchModels.java",
    "src/main/java/ru/mirea/autopartsstore/finder/TelegramBot.java",
    "src/main/java/ru/mirea/autopartsstore/fitment/entity/VehicleApplication.java",
    "src/main/java/ru/mirea/autopartsstore/fitment/repository/PartFitmentRepository.java",
    "src/main/resources/db/migration/V8__fapi_curated_demo_catalog.sql",
    "src/test/java/ru/mirea/autopartsstore/finder/PartFinderServiceTest.java",
]

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--project', type=Path, default=Path.cwd(), help='Existing AutoPartsStore root')
    parser.add_argument('--archive', type=Path, default=Path(__file__).resolve().parent/'AutoPartsStore_local_only_fixed.zip')
    parser.add_argument('--dry-run',action='store_true')
    args=parser.parse_args()
    project=args.project.resolve()
    if not (project/'pom.xml').is_file() or not (project/'frontend/package.json').is_file():
        sys.exit('Ошибка: --project должен указывать на корень AutoPartsStore (пом.xml и frontend).')
    if (project/'src/main/java/ru/mirea/autopartsstore/finder/service/PartFinderService.java').is_file():
        sys.exit('Этот установщик предназначен для старой версии проекта. В текущей версии демо уже включено, '
                 'а пакеты разделены; установка старого архива создаст дубли Spring-компонентов. Файлы не изменены.')
    if not args.archive.is_file():
        sys.exit('Нет архива: '+str(args.archive))
    with ZipFile(args.archive) as zipf:
        staged={}
        for rel in FILES:
            name='AutoPartsStore/'+rel
            try: staged[rel]=zipf.read(name)
            except KeyError: sys.exit('Отсутствует файл в архиве: '+name)
    # Never change the already-applied Flyway migration: checksum risk.
    migration='src/main/resources/db/migration/V8__fapi_curated_demo_catalog.sql'
    mpath=project/migration
    if mpath.exists() and mpath.read_bytes()!=staged[migration]:
        sys.exit('V8 миграция уже существует и отличается. Файлы не изменены. Не перезаписывайте применённую Flyway миграцию.')
    replace=[rel for rel in FILES if not (project/rel).exists() or (project/rel).read_bytes()!=staged[rel]]
    print('Будут добавлены или заменены файлы:',len(replace))
    for rel in replace: print('  ',rel)
    if args.dry_run:
        print('Проверка завершена, файлы не изменены. Для установки запустите без --dry-run.')
        return
    if not replace:
        print('Все файлы уже соответствуют архиву.')
        return
    backup=project/'.autoparts_backups'/datetime.now().strftime('%Y%m%d_%H%M%S')
    backup.mkdir(parents=True,exist_ok=False)
    existed=[]
    for rel in replace:
        p=project/rel
        if p.exists():
            target=backup/rel
            target.parent.mkdir(parents=True,exist_ok=True)
            shutil.copy2(p,target)
            existed.append(rel)
    (backup/'backup_manifest.txt').write_text('\n'.join(existed)+'\n',encoding='utf-8')
    for rel in replace:
        p=project/rel
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_bytes(staged[rel])
    print('\nГотово. Резервные копии прежних файлов: ',backup)
    print('Проверьте git diff, затем перезапустите Spring Boot и Vite.')
    print('Ваши .env, Git и база данных не изменены.')

if __name__=='__main__': main()
