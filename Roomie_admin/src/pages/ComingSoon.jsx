import { Empty, PageHeader } from '../components/ui';

export default function ComingSoon({ title }) {
  return (
    <>
      <PageHeader title={title} />
      <Empty>Chức năng này chưa làm. Trang đã có sẵn trong menu để nhóm bổ sung sau.</Empty>
    </>
  );
}
