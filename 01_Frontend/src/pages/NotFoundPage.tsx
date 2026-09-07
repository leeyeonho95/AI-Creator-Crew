import { Link } from 'react-router'
import { PATH } from '@/shared/config/routes'

export default function NotFoundPage() {
  return (
    <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3 text-center">
      <span className="font-mono text-xs tracking-widest text-mute">404</span>
      <h1 className="text-2xl text-ink">없는 페이지다</h1>
      <Link to={PATH.HOME} className="mt-2 text-sm text-accent underline underline-offset-4">
        갤러리로
      </Link>
    </div>
  )
}
