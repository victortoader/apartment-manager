import React from 'react';
import { useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAuth } from './AuthContext';
import type { Apartment } from './types';

interface ApartmentHeaderProps {
  apartment: Apartment;
  backTo?: string;
}

// The white bar at the top of the apartment pages: back, apartment name, presentation, new inspection.
function ApartmentHeader({ apartment, backTo = '/' }: ApartmentHeaderProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const { user } = useAuth();
  const isOwner = user?.role === 'OWNER';
  const canInspect = user?.role === 'OWNER' || user?.role === 'ADMIN';

  return (
    <header>
      <button className="btn-back" onClick={() => navigate(backTo)}>{t('detail.back')}</button>
      <h1>{apartment.title}</h1>
      {isOwner && (
        <a href={`/presentations/apartments/${apartment.id}`} className="btn-back" target="_blank" rel="noreferrer">{t('apartmentList.presentation')}</a>
      )}
      {canInspect && (
        <a href={`/apartments/${apartment.id}/inspections/new`} className="btn-primary">{t('inspection.createNew')}</a>
      )}
    </header>
  );
}

export default ApartmentHeader;
